package cz.googlenewsplus;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.net.ConnectivityManager;
import android.util.Log;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Stáhne nové zprávy s náhledy a překreslí widget. Běží v nastaveném intervalu a po klepnutí na Obnovit. */
public final class ObnovaJob extends JobService {
    private static final String TAG = "ZpravyPlus";
    private static final int PRAVIDELNA = 1, RUCNI = 2;
    /** Pauza po odmítnutí Googlem (HTTP 429). */
    private static final long PAUZA = 30 * 60_000L;
    /** Po kolika článcích se zjišťují náhledy. */
    private static final int SKUPINA = 8;
    private static final Object ZAMEK = new Object();

    private final Map<Integer, AtomicBoolean> zastaveno = new ConcurrentHashMap<>();

    static void naplanuj(Context ctx) {
        Uloziste u = new Uloziste(ctx);
        int sit = u.iMobilniData() ? JobInfo.NETWORK_TYPE_ANY : JobInfo.NETWORK_TYPE_UNMETERED;
        long interval = intervalMs(u);
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        JobInfo stara = js.getPendingJob(PRAVIDELNA);
        if (stara != null && stara.getNetworkType() == sit && stara.getIntervalMillis() == interval) return;
        js.schedule(new JobInfo.Builder(PRAVIDELNA, new ComponentName(ctx, ObnovaJob.class))
            .setPeriodic(interval).setRequiredNetworkType(sit).setPersisted(true).build());
    }

    private static long intervalMs(Uloziste u) {
        return u.intervalMinut() * 60_000L;
    }

    static void zrus(Context ctx) {
        ctx.getSystemService(JobScheduler.class).cancelAll();
    }

    /** Obnova na přání uživatele, i na mobilních datech. Bez připojení počká, až bude. */
    static void hned(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        JobInfo.Builder b = new JobInfo.Builder(RUCNI, new ComponentName(ctx, ObnovaJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        // přednostní spuštění má denní kvótu, po jejím vyčerpání stačí obyčejné
        if (js.schedule(b.setExpedited(true).build()) != JobScheduler.RESULT_SUCCESS) js.schedule(b.setExpedited(false).build());
    }

    /** Po otevření celé obrazovky: obnoví zprávy, které jsou starší než nastavený interval. Wi-Fi a pauzu respektuje. */
    static void kdyzJsouStare(Context ctx) {
        Uloziste u = new Uloziste(ctx);
        long ted = System.currentTimeMillis();
        if (ted - u.obnoveno() < intervalMs(u) || ted < u.pauzaDo() || cekaRucni(ctx)) return;
        ConnectivityManager c = ctx.getSystemService(ConnectivityManager.class);
        boolean prvni = u.obnoveno() == 0; // po instalaci nečekat na Wi-Fi, jinak by obrazovka zůstala prázdná
        if (prvni || c.getActiveNetwork() != null && (u.iMobilniData() || !c.isActiveNetworkMetered())) ZpravyWidget.obnov(ctx);
    }

    /** Obnova na přání uživatele čeká na spuštění nebo právě běží. */
    static boolean cekaRucni(Context ctx) {
        return ctx.getSystemService(JobScheduler.class).getPendingJob(RUCNI) != null;
    }

    @Override
    public boolean onStartJob(JobParameters parametry) {
        AtomicBoolean stop = new AtomicBoolean();
        zastaveno.put(parametry.getJobId(), stop);
        new Thread(() -> {
            synchronized (ZAMEK) {
                // první pravidelná obnova přijde hned po ruční, ta by jen zbytečně opakovala dotazy
                Uloziste u = new Uloziste(this);
                boolean cerstve = System.currentTimeMillis() - u.obnoveno() < intervalMs(u) / 4;
                if (!stop.get() && !(cerstve && parametry.getJobId() == PRAVIDELNA)) obnov(this, stop);
            }
            if (!stop.get()) jobFinished(parametry, false);
        }, "obnova").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters parametry) {
        AtomicBoolean stop = zastaveno.get(parametry.getJobId());
        if (stop != null) stop.set(true);
        return parametry.getJobId() == RUCNI;
    }

    private static void obnov(Context ctx, AtomicBoolean stop) {
        Uloziste u = new Uloziste(ctx);
        if (System.currentTimeMillis() < u.pauzaDo()) {
            ZpravyWidget.vykresli(ctx, ZpravyWidget.stav(u));
            return;
        }
        long predtim = Zpravy.preneseno.get();
        boolean uspech = false;
        String chyba = "";
        try {
            chyba = stahni(ctx, u, stop);
            uspech = !stop.get();
        } catch (Zpravy.PrilisDotazuException e) {
            long pauzaDo = System.currentTimeMillis() + PAUZA;
            u.ulozPauzu(pauzaDo);
            chyba = "Google omezil dotazy, další pokus po " + ZpravyWidget.kdy(pauzaDo);
        } catch (IOException e) {
            Log.w(TAG, "Obnova se nepovedla", e);
            chyba = "Zprávy se nepodařilo stáhnout";
        } catch (RuntimeException e) {
            Log.e(TAG, "Chyba při obnově", e);
            chyba = "Chyba při obnově: " + e.getClass().getSimpleName();
        }
        u.prictiData(Zpravy.preneseno.get() - predtim);
        u.ulozStav(uspech, chyba);
        ZpravyWidget.vykresli(ctx, ZpravyWidget.stav(u));
    }

    /** @return upozornění pro uživatele, nebo prázdný text */
    private static String stahni(Context ctx, Uloziste u, AtomicBoolean stop) throws IOException {
        Map<String, String> adresy = new LinkedHashMap<>(); // název seznamu a jeho adresa
        for (String[] r : Zpravy.RUBRIKY) if (u.rubriky().contains(r[0])) adresy.put(r[1], Zpravy.adresaRubriky(r[0]));
        for (String t : Uloziste.radky(u.temata())) adresy.put(t, Zpravy.adresaTematu(t));
        List<List<Zpravy.Clanek>> seznamy = new ArrayList<>();
        List<String> nenacteno = new ArrayList<>();
        for (Map.Entry<String, String> a : adresy.entrySet()) {
            try {
                seznamy.add(Zpravy.seznam(a.getValue()));
            } catch (Zpravy.PrilisDotazuException e) {
                throw e;
            } catch (IOException e) {
                Log.w(TAG, "Seznam nejde stáhnout: " + a.getKey(), e);
                nenacteno.add(a.getKey());
                if (nenacteno.size() == adresy.size()) throw e;
            }
        }
        List<Zpravy.Clanek> clanky = Zpravy.smichej(seznamy, u.skryteZdroje(), Uloziste.radky(u.slova()), System.currentTimeMillis());
        if (clanky.isEmpty()) return adresy.isEmpty() ? "Vyber v nastavení aspoň jednu rubriku" : "Žádné zprávy";

        Map<String, Uloziste.Ulozeny> nahledy = new ConcurrentHashMap<>(u.nahledy());
        List<Zpravy.Clanek> chybi = new ArrayList<>();
        for (Zpravy.Clanek c : clanky) if (!nahledy.containsKey(c.id) || !nahledy.get(c.id).hotovy) chybi.add(c);
        // po instalaci a změně nastavení ukázat titulky hned a náhledy doplňovat, jinak překreslit až nakonec
        boolean prubezne = chybi.size() > clanky.size() / 2;
        Map<String, Zpravy.Nahled> irozhlas = irozhlas(chybi);
        int bezAdresy = 0;
        try {
            for (int i = 0; i < chybi.size() && !stop.get(); i += SKUPINA) {
                if (prubezne) {
                    u.ulozKarty(karty(clanky, nahledy));
                    ZpravyWidget.vykresli(ctx, "Obnovuji…");
                }
                bezAdresy += skupina(u, chybi.subList(i, Math.min(chybi.size(), i + SKUPINA)), nahledy, irozhlas);
            }
        } finally { // i po chybě uložit, co se stihlo
            u.ulozNahledy(nahledy);
            u.ulozKarty(karty(clanky, nahledy));
        }
        if (bezAdresy >= 5 && bezAdresy > chybi.size() * 0.8) return "Google změnil odkazy, náhledy teď nejdou";
        return nenacteno.isEmpty() ? "" : "Nenačetlo se: " + String.join(", ", nenacteno);
    }

    /** Zjistí náhledy pro několik článků. @return u kolika z nich Google nevydal adresu */
    private static int skupina(Uloziste u, List<Zpravy.Clanek> clanky, Map<String, Uloziste.Ulozeny> nahledy,
                               Map<String, Zpravy.Nahled> irozhlas) throws IOException {
        List<String> bezUrl = new ArrayList<>();
        for (Zpravy.Clanek c : clanky) {
            Uloziste.Ulozeny n = nahledy.computeIfAbsent(c.id, id -> new Uloziste.Ulozeny());
            if (n.url.isEmpty() && Zpravy.zIrozhlasu(c, irozhlas) == null) bezUrl.add(c.id);
        }
        Map<String, String> adresy = Zpravy.adresyVydavatelu(bezUrl);
        ExecutorService vlakna = Executors.newFixedThreadPool(6);
        for (Zpravy.Clanek c : clanky) {
            Uloziste.Ulozeny n = nahledy.get(c.id);
            if (adresy.containsKey(c.id)) n.url = adresy.get(c.id);
            else if (bezUrl.contains(c.id)) {
                n.nepovedlSe();
                continue;
            }
            vlakna.execute(() -> {
                try {
                    dopln(u, c, n, irozhlas);
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Bez náhledu: " + c.zdroj + ", " + e);
                    n.nepovedlSe();
                }
            });
        }
        vlakna.shutdown();
        try {
            if (!vlakna.awaitTermination(2, TimeUnit.MINUTES)) vlakna.shutdownNow();
        } catch (InterruptedException e) {
            vlakna.shutdownNow();
        }
        return bezUrl.size() - adresy.size();
    }

    private static void dopln(Uloziste u, Zpravy.Clanek c, Uloziste.Ulozeny n, Map<String, Zpravy.Nahled> irozhlas) throws IOException {
        Zpravy.Nahled v = Zpravy.zIrozhlasu(c, irozhlas);
        if (v == null) v = Zpravy.nahled(n.url, c.titulek, irozhlas);
        n.url = v.url;
        n.perex = v.perex;
        if (v.obrazek != null) {
            try {
                n.obrazek = u.ulozObrazek(c.id, Zpravy.stahni(v.obrazek, null, null, null, 8_000_000).data);
            } catch (Zpravy.HttpException e) {
                Log.w(TAG, "Bez obrázku: " + c.zdroj + ", " + e);
            }
        }
        n.hotovy = true;
    }

    private static Map<String, Zpravy.Nahled> irozhlas(List<Zpravy.Clanek> chybi) {
        for (Zpravy.Clanek c : chybi) {
            if (!Zpravy.zjednodus(c.zdroj).contains("irozhlas")) continue;
            try {
                return Zpravy.irozhlas();
            } catch (IOException e) {
                Log.w(TAG, "RSS iROZHLASu nejde stáhnout", e);
                break;
            }
        }
        return Collections.emptyMap();
    }

    private static List<Uloziste.Karta> karty(List<Zpravy.Clanek> clanky, Map<String, Uloziste.Ulozeny> nahledy) {
        List<Uloziste.Karta> l = new ArrayList<>();
        for (Zpravy.Clanek c : clanky) {
            Uloziste.Karta k = new Uloziste.Karta();
            k.id = c.id;
            k.titulek = c.titulek;
            k.zdroj = c.zdroj;
            k.cas = c.cas;
            k.odkaz = c.odkazGoogle();
            Uloziste.Ulozeny n = nahledy.get(c.id);
            if (n != null) {
                if (!n.url.isEmpty()) k.odkaz = n.url;
                k.perex = n.perex;
                k.obrazek = n.obrazek;
            }
            for (Zpravy.Clanek z : c.jinde) {
                Uloziste.Karta j = new Uloziste.Karta();
                j.titulek = z.titulek;
                j.zdroj = z.zdroj;
                j.odkaz = z.odkazGoogle();
                k.jinde.add(j);
            }
            l.add(k);
        }
        return l;
    }
}
