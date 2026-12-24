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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Stáhne nové zprávy s náhledy a překreslí widget. Běží v nastaveném intervalu a po klepnutí na Obnovit. */
public final class ObnovaJob extends JobService {
    private static final String TAG = "ZpravyPlus";
    private static final int PRAVIDELNA = 1, RUCNI = 2;
    /** Pauza po odmítnutí Googlem (HTTP 429). */
    private static final long PAUZA = 30 * 60_000L;
    /** Pauza, když Google přestal vydávat adresy článků. */
    private static final long PAUZA_ZMENA = 6 * 3600_000L;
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
                boolean pravidelna = parametry.getJobId() == PRAVIDELNA;
                if (!stop.get() && !(cerstve && pravidelna) && obnov(this, stop)) Upozorneni.zpracuj(this, u, pravidelna);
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

    /** @return povedlo se */
    private static boolean obnov(Context ctx, AtomicBoolean stop) {
        Uloziste u = new Uloziste(ctx);
        long predtim = Zpravy.preneseno.get();
        boolean uspech = false;
        String chyba = "";
        try {
            chyba = stahni(ctx, u, stop);
            uspech = !stop.get();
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
        return uspech;
    }

    /** @return upozornění pro uživatele, nebo prázdný text */
    private static String stahni(Context ctx, Uloziste u, AtomicBoolean stop) throws IOException {
        Set<String> rubriky = u.rubriky();
        List<String> temata = Uloziste.radky(u.temata()), weby = Weby.adresy(u.weby());
        if (rubriky.isEmpty() && temata.isEmpty() && weby.isEmpty()) return "Vyber v nastavení aspoň jednu rubriku";

        List<String> nenacteno = new ArrayList<>();
        List<Zpravy.Seznam> seznamy = new ArrayList<>();
        String upozorneni = "";
        if (!rubriky.isEmpty() || !temata.isEmpty()) {
            seznamy = zGooglu(u, rubriky, temata, nenacteno);
            if (seznamy.isEmpty()) {
                nenacteno.clear();
                seznamy = Weby.zaloha(rubriky, temata);
                upozorneni = "Google neodpovídá, zprávy přímo od vydavatelů";
            }
        }
        seznamy.addAll(zWebu(u, weby, nenacteno));
        if (seznamy.stream().allMatch(s -> s.clanky.isEmpty())) throw new IOException("nenačetl se žádný seznam");
        if (!nenacteno.isEmpty()) upozorneni += (upozorneni.isEmpty() ? "" : ". ") + "Nenačetlo se: " + String.join(", ", nenacteno);

        List<Zpravy.Clanek> vse = Zpravy.smichej(seznamy, u.skryteZdroje(), Uloziste.radky(u.slova()), System.currentTimeMillis());
        List<Zpravy.Clanek> mimoVyber = u.webyVeVyberu() ? new ArrayList<>() : Zpravy.oddelWeby(vse);
        if (u.razeni()) {
            Zajem z = u.zajem();
            vse = z.serad(vse);
            mimoVyber = z.serad(mimoVyber);
        }
        List<Zpravy.Clanek> clanky = Zpravy.vyber(vse, mimoVyber);
        if (clanky.isEmpty()) return "Žádné zprávy";
        try {
            nahledy(ctx, u, clanky, stop);
        } catch (Zpravy.PrilisDotazuException e) {
            return pauza(u, PAUZA);
        } catch (ZmenaGoogluException e) {
            pauza(u, PAUZA_ZMENA);
            return stahni(ctx, u, stop); // teď už ze zálohy
        }
        return upozorneni;
    }

    /** Rubriky a témata z Googlu. Prázdný seznam, když Google neodpovídá nebo má pauzu. */
    private static List<Zpravy.Seznam> zGooglu(Uloziste u, Set<String> rubriky, List<String> temata, List<String> nenacteno) {
        List<Zpravy.Seznam> seznamy = new ArrayList<>();
        if (System.currentTimeMillis() < u.pauzaDo()) return seznamy;
        Map<String, String> adresy = new LinkedHashMap<>(); // kód záložky a adresa
        try {
            for (String[] r : Zpravy.RUBRIKY) if (rubriky.contains(r[0])) adresy.put(r[0], Zpravy.adresaRubriky(r[0]));
            for (String t : temata) adresy.put(Zpravy.TEMA + t, Zpravy.adresaTematu(t));
            for (Map.Entry<String, String> a : adresy.entrySet()) {
                try {
                    List<Zpravy.Clanek> l = Zpravy.seznam(a.getValue());
                    if (a.getKey().startsWith(Zpravy.TEMA)) l = Tema.zGooglu(l, Zpravy.nazevZalozky(a.getKey()));
                    seznamy.add(new Zpravy.Seznam(a.getKey(), l));
                } catch (Zpravy.PrilisDotazuException e) {
                    throw e;
                } catch (IOException e) {
                    Log.w(TAG, "Seznam nejde stáhnout: " + a.getKey(), e);
                    nenacteno.add(Zpravy.nazevZalozky(a.getKey()));
                }
            }
        } catch (IOException e) {
            pauza(u, PAUZA);
            seznamy.clear();
        }
        return seznamy;
    }

    /** Weby uživatele, stahují se souběžně. */
    private static List<Zpravy.Seznam> zWebu(Uloziste u, List<String> weby, List<String> nenacteno) throws IOException {
        List<Zpravy.Seznam> seznamy = new ArrayList<>();
        if (weby.isEmpty()) return seznamy;
        ExecutorService vlakna = Executors.newFixedThreadPool(6);
        Map<String, Future<List<Zpravy.Clanek>>> stahovane = new LinkedHashMap<>();
        for (String w : weby) stahovane.put(w, vlakna.submit(() -> Weby.stahni(w, null)));
        vlakna.shutdown();
        Map<String, String> nazvy = new LinkedHashMap<>();
        for (Map.Entry<String, Future<List<Zpravy.Clanek>>> s : stahovane.entrySet()) {
            try {
                List<Zpravy.Clanek> l = s.getValue().get();
                nazvy.put(s.getKey(), l.get(0).zdroj);
                seznamy.add(new Zpravy.Seznam(Weby.kod(s.getKey()), l));
            } catch (ExecutionException | InterruptedException e) {
                Log.w(TAG, "RSS nejde stáhnout: " + s.getKey(), e);
                nenacteno.add(Weby.domena(s.getKey()));
            }
        }
        u.ulozNazvyWebu(nazvy);
        return seznamy;
    }

    private static String pauza(Uloziste u, long jakDlouho) {
        long pauzaDo = System.currentTimeMillis() + jakDlouho;
        u.ulozPauzu(pauzaDo);
        return "Google omezil dotazy, další pokus po " + ZpravyWidget.kdy(pauzaDo);
    }

    /** Google nevydává adresy článků, protože něco změnil. Oprava patří do {@link Zpravy#adresyVydavatelu}. */
    private static final class ZmenaGoogluException extends IOException {
    }

    /** Doplní náhledy a průběžně ukládá karty. Výběr do widgetu je v seznamu první, záložky přijdou na řadu po něm. */
    private static void nahledy(Context ctx, Uloziste u, List<Zpravy.Clanek> clanky, AtomicBoolean stop) throws IOException {
        Map<String, Uloziste.Ulozeny> nahledy = new ConcurrentHashMap<>(u.nahledy());
        List<Zpravy.Clanek> chybi = new ArrayList<>();
        for (Zpravy.Clanek c : clanky) if (!nahledy.containsKey(c.id) || !nahledy.get(c.id).hotovy) chybi.add(c);
        // po instalaci a změně nastavení ukázat titulky hned a náhledy doplňovat, jinak překreslit až nakonec
        boolean prubezne = chybi.size() > clanky.size() / 2;
        Map<String, Zpravy.Nahled> irozhlas = irozhlas(chybi);
        int dotazu = 0, bezAdresy = 0;
        Zpravy.PrilisDotazuException odmitnuto = null;
        try {
            for (int i = 0; i < chybi.size() && !stop.get(); i += SKUPINA) {
                if (prubezne) {
                    u.ulozKarty(karty(clanky, nahledy));
                    ZpravyWidget.vykresli(ctx, "Obnovuji…");
                }
                List<Zpravy.Clanek> cast = new ArrayList<>(chybi.subList(i, Math.min(chybi.size(), i + SKUPINA)));
                if (odmitnuto != null) cast.removeIf(c -> c.nahled == null);
                int[] google;
                try {
                    google = skupina(u, cast, nahledy, irozhlas);
                } catch (Zpravy.PrilisDotazuException e) {
                    odmitnuto = e;
                    i -= SKUPINA; // tuhle skupinu znovu a dál už jen články z RSS vydavatelů, ty Google nepotřebují
                    continue;
                }
                dotazu += google[0];
                bezAdresy += google[1];
                if (bezAdresy >= 5 && bezAdresy > dotazu * 0.8) throw new ZmenaGoogluException();
            }
            if (odmitnuto != null) throw odmitnuto;
        } finally { // i po chybě uložit, co se stihlo
            u.ulozNahledy(nahledy);
            u.ulozKarty(karty(clanky, nahledy));
        }
    }

    /** Zjistí náhledy pro několik článků. @return na kolik adres se ptal Googlu a kolik jich Google nevydal */
    private static int[] skupina(Uloziste u, List<Zpravy.Clanek> clanky, Map<String, Uloziste.Ulozeny> nahledy,
                                 Map<String, Zpravy.Nahled> irozhlas) throws IOException {
        List<String> bezUrl = new ArrayList<>();
        for (Zpravy.Clanek c : clanky) {
            Uloziste.Ulozeny n = nahledy.computeIfAbsent(c.id, id -> new Uloziste.Ulozeny());
            if (c.nahled != null) n.url = c.nahled.url;
            else if (n.url.isEmpty() && Zpravy.zIrozhlasu(c, irozhlas) == null) bezUrl.add(c.id);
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
        return new int[] {bezUrl.size(), bezUrl.size() - adresy.size()};
    }

    private static void dopln(Uloziste u, Zpravy.Clanek c, Uloziste.Ulozeny n, Map<String, Zpravy.Nahled> irozhlas) throws IOException {
        Zpravy.Nahled v = c.nahled != null ? c.nahled : Zpravy.zIrozhlasu(c, irozhlas);
        if (v != null) {
            n.url = v.url;
            n.perex = v.perex;
            n.obrazek = obrazek(u, c, v.obrazek);
        }
        // náhled není v RSS celý, nebo je obrázek moc malý
        if (v == null || c.nahled != null && (n.perex.isEmpty() || n.obrazek.isEmpty())) {
            v = Zpravy.nahled(n.url, c.titulek, irozhlas);
            if (n.perex.isEmpty()) n.perex = v.perex;
            if (n.obrazek.isEmpty()) n.obrazek = obrazek(u, c, v.obrazek);
        }
        n.hotovy = true;
    }

    private static String obrazek(Uloziste u, Zpravy.Clanek c, String adresa) throws IOException {
        if (adresa == null) return "";
        try {
            return u.ulozObrazek(c.id, Zpravy.stahni(adresa, null, null, null, 8_000_000).data);
        } catch (Zpravy.HttpException e) {
            Log.w(TAG, "Bez obrázku: " + c.zdroj + ", " + e);
            return "";
        }
    }

    private static Map<String, Zpravy.Nahled> irozhlas(List<Zpravy.Clanek> chybi) {
        for (Zpravy.Clanek c : chybi) {
            if (c.nahled != null || !Zpravy.zjednodus(c.zdroj).contains("irozhlas")) continue;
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
            k.odkaz = c.odkaz();
            k.vyber = c.vyber;
            k.zalozky.addAll(c.zalozky);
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
                j.odkaz = z.odkaz();
                k.jinde.add(j);
            }
            l.add(k);
        }
        return l;
    }
}
