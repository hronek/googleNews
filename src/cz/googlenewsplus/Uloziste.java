package cz.googlenewsplus;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.net.Uri;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Nastavení, seznam zpráv k zobrazení, uložené náhledy a zmenšené obrázky. */
final class Uloziste {
    private static final long PLATNOST_MS = 7 * 24 * 3600_000L;
    /** Rozměr uložených obrázků, menší mají stejný poměr stran. */
    static final int SIRKA = 1000, VYSKA = 563;
    private static final int NEJMENSI_SIRKA = 200;
    static final String VSE = "VSE", ULOZENE = "ULOZENE";
    /** Nabízené intervaly obnovy v minutách, méně než 15 Android nedovolí. */
    static final int[] INTERVALY = {15, 30, 60, 120, 240};

    /** Jedna karta ve widgetu. */
    static final class Karta {
        String id, titulek, zdroj, odkaz, perex = "", obrazek = "";
        long cas;
        /** Články jiných vydavatelů o téže události, vyplněné mají jen titulek, zdroj a odkaz. */
        List<Karta> jinde = new ArrayList<>();
        /** Kódy záložek, do kterých patří. */
        List<String> zalozky = new ArrayList<>();
        /** Patří do widgetu a záložky Vše. */
        boolean vyber = true;
        /** Uživatel už článek otevřel nebo slyšel. Neukládá se, doplňuje se při čtení. */
        boolean prectena;
        /** Uživatel ji jen prolistoval. Ukazuje se jako přečtená, ale čtení nahlas ji nepřeskočí. Neukládá se. */
        boolean prolistovana;

        boolean seda() {
            return prectena || prolistovana;
        }
    }

    /** Uložený výsledek zjišťování náhledu. */
    static final class Ulozeny {
        /** Adresa vydavatele, prázdná dokud ji Google nevydal. */
        String url = "";
        String perex = "", obrazek = "";
        long cas = System.currentTimeMillis();
        /** Kolikrát se náhled nepodařilo zjistit. */
        int pokusy;
        /** Už se znovu nezjišťuje: náhled je stažený, nebo se ani napotřetí nepovedl. */
        boolean hotovy;

        void nepovedlSe() {
            hotovy = ++pokusy >= 3;
        }
    }

    private final Context ctx;
    private final SharedPreferences p;

    Uloziste(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        p = this.ctx.getSharedPreferences("nastaveni", Context.MODE_PRIVATE);
        if (!p.contains("webyZarazeny")) zaradWeby();
    }

    /**
     * Jen jednou, po instalaci nebo po aktualizaci ze starší verze: přidá výchozí weby a zařadí je do kategorií. Verze 6 už
     * je přidala bez kategorií, po ní se jen zařadí. Co uživatel smaže nebo přesune, se nevrátí.
     */
    private void zaradWeby() {
        p.edit().putString("weby", Weby.zarad(weby(), !p.contains("webyDoplneny")))
            .putBoolean("webyDoplneny", true).putBoolean("webyZarazeny", true).apply();
    }

    // ---------------------------------------------------------------- nastavení

    Set<String> rubriky() {
        return new HashSet<>(p.getStringSet("rubriky", new HashSet<>(Arrays.asList("HLAVNI", "NATION", "WORLD"))));
    }

    String temata() {
        return p.getString("temata", "");
    }

    /** Zdroje, které uživatel nechce vidět. */
    List<String> skryteZdroje() {
        return radky(p.getString("skryte", ""));
    }

    void skryjZdroj(String zdroj) {
        p.edit().putString("skryte", String.join("\n", skryteZdroje()) + "\n" + zdroj.trim()).apply();
    }

    void vratZdroj(String zdroj) {
        List<String> l = skryteZdroje();
        l.remove(zdroj);
        p.edit().putString("skryte", String.join("\n", l)).apply();
    }

    /** Adresy RSS, které si uživatel přidal, s názvy kategorií, viz {@link Weby#kategorie}. */
    String weby() {
        return p.getString("weby", "");
    }

    /** Ukazovat články z webů uživatele i ve widgetu a v záložce Vše. */
    boolean webyVeVyberu() {
        return p.getBoolean("webyVeVyberu", false);
    }

    /** Kódy a názvy kategorií a webů, viz {@link Weby#nabidka}. */
    Map<String, String> nabidkaWebu() {
        JSONObject o = objekt("weby.json");
        Map<String, String> zname = new HashMap<>();
        for (Iterator<String> i = o.keys(); i.hasNext(); ) {
            String adresa = i.next();
            zname.put(adresa, o.optString(adresa));
        }
        return Weby.nabidka(weby(), zname);
    }

    /** Zapamatuje si názvy z právě stažených RSS. Weby, které se teď nenačetly, si nechají dřívější. */
    void ulozNazvyWebu(Map<String, String> nazvy) throws IOException {
        JSONObject o = objekt("weby.json");
        try {
            for (Map.Entry<String, String> e : nazvy.entrySet()) o.put(e.getKey(), e.getValue());
        } catch (JSONException e) {
            throw new IOException(e);
        }
        zapis("weby.json", o.toString());
    }

    /** Slova, která nesmí být v titulku. */
    String slova() {
        return p.getString("slova", "");
    }

    boolean iMobilniData() {
        return p.getBoolean("mobilniData", false);
    }

    /** Řadit zprávy podle toho, co uživatel čte. */
    boolean razeni() {
        return p.getBoolean("razeni", true);
    }

    /** Zprávy, které uživatel prolistuje na celé obrazovce, ukazovat jako přečtené. */
    boolean iProlistovane() {
        return p.getBoolean("iProlistovane", true);
    }

    /** Upozorňovat na nové zprávy k tématům. */
    boolean upozorneni() {
        return p.getBoolean("upozorneni", false);
    }

    /** Jak často se zprávy obnovují samy. */
    int intervalMinut() {
        return p.getInt("intervalMinut", 30);
    }

    /** Celé nastavení najednou. */
    JSONObject nastaveni() throws JSONException {
        return new JSONObject().put("rubriky", new JSONArray(rubriky())).put("temata", temata())
            .put("skryte", String.join("\n", skryteZdroje())).put("slova", slova()).put("weby", weby())
            .put("webyVeVyberu", webyVeVyberu()).put("mobilniData", iMobilniData()).put("intervalMinut", intervalMinut())
            .put("razeni", razeni()).put("iProlistovane", iProlistovane()).put("upozorneni", upozorneni());
    }

    /** Uloží nastavení ve tvaru z {@link #nastaveni()}, co v něm chybí, zůstane. Když je něco špatně, nezmění se nic. */
    void ulozNastaveni(JSONObject nove) throws JSONException {
        JSONObject n = nastaveni();
        for (Iterator<String> i = n.keys(); i.hasNext(); ) {
            String klic = i.next();
            if (nove.has(klic)) n.put(klic, nove.get(klic));
        }
        Set<String> rubriky = new HashSet<>();
        JSONArray a = n.getJSONArray("rubriky");
        for (String[] r : Zpravy.RUBRIKY) for (int i = 0; i < a.length(); i++) if (r[0].equals(a.getString(i))) rubriky.add(r[0]);
        int interval = n.getInt("intervalMinut");
        if (Arrays.stream(INTERVALY).noneMatch(i -> i == interval)) throw new JSONException("interval " + interval);
        p.edit().putStringSet("rubriky", rubriky).putString("temata", n.getString("temata"))
            .putString("skryte", n.getString("skryte")).putString("slova", n.getString("slova")).putString("weby", n.getString("weby"))
            .putBoolean("webyVeVyberu", n.getBoolean("webyVeVyberu")).putBoolean("mobilniData", n.getBoolean("mobilniData")).putInt("intervalMinut", interval)
            .putBoolean("razeni", n.getBoolean("razeni")).putBoolean("iProlistovane", n.getBoolean("iProlistovane")).putBoolean("upozorneni", n.getBoolean("upozorneni")).apply();
    }

    static List<String> radky(String s) {
        Set<String> l = new LinkedHashSet<>();
        for (String r : s.split("\n")) if (!r.isBlank()) l.add(r.trim());
        return new ArrayList<>(l);
    }

    // ---------------------------------------------------------------- stav a spotřeba dat

    /** Čas poslední úspěšné obnovy, 0 když ještě žádná nebyla. */
    long obnoveno() {
        return p.getLong("obnoveno", 0);
    }

    /** Hláška o posledním problému, prázdná když je vše v pořádku. */
    String chyba() {
        return p.getString("chyba", "");
    }

    void ulozStav(boolean uspech, String chyba) {
        SharedPreferences.Editor e = p.edit().putString("chyba", chyba);
        if (uspech) e.putLong("obnoveno", System.currentTimeMillis());
        e.apply();
    }

    /** Do kdy se nemá nic posílat na Google, protože odmítl příliš mnoho dotazů. */
    long pauzaDo() {
        return p.getLong("pauzaDo", 0);
    }

    void ulozPauzu(long doKdy) {
        p.edit().putLong("pauzaDo", doKdy).apply();
    }

    void prictiData(long bajtu) {
        String dnes = LocalDate.now().toString();
        boolean novy = !dnes.equals(p.getString("dataDen", ""));
        p.edit().putString("dataDen", dnes).putLong("dataNaposledy", bajtu)
            .putLong("dataDnes", (novy ? 0 : p.getLong("dataDnes", 0)) + bajtu)
            .putLong("dataCelkem", p.getLong("dataCelkem", 0) + bajtu)
            .putString("dataOd", p.getString("dataOd", dnes)).apply();
    }

    String spotreba() {
        if (!p.contains("dataOd")) return "Zatím se nic nestahovalo.";
        boolean dnes = LocalDate.now().toString().equals(p.getString("dataDen", ""));
        LocalDate od = LocalDate.parse(p.getString("dataOd", ""));
        return String.format("Staženo naposledy %.1f MB, dnes %.1f MB, od %d. %d. celkem %.1f MB.", mb("dataNaposledy"),
            dnes ? mb("dataDnes") : 0f, od.getDayOfMonth(), od.getMonthValue(), mb("dataCelkem"));
    }

    private float mb(String klic) {
        return p.getLong(klic, 0) / 1048576f;
    }

    // ---------------------------------------------------------------- zprávy a náhledy

    /** Karty k zobrazení. Skryté zdroje a slova se vynechávají i tady, aby se změna projevila hned bez stahování. */
    List<Karta> karty() {
        List<Karta> l = new ArrayList<>();
        List<String> zdroje = skryteZdroje(), slova = radky(slova());
        JSONObject prectene = prectene(), prolistovane = iProlistovane() ? objekt("prolistovane.json") : new JSONObject();
        try {
            JSONArray a = new JSONArray(cti("karty.json", "[]"));
            for (int i = 0; i < a.length(); i++) {
                Karta k = karta(a.getJSONObject(i));
                if (Zpravy.jeSkryty(k.zdroj, zdroje) || Zpravy.maSlovo(k.titulek, slova)) continue;
                k.jinde.removeIf(j -> Zpravy.jeSkryty(j.zdroj, zdroje));
                k.prectena = jePrectena(prectene, k);
                k.prolistovana = prolistovane.has(klic(k));
                l.add(k);
            }
        } catch (JSONException e) {
            l.clear();
        }
        return l;
    }

    /** Karty do widgetu a záložky Vše. */
    List<Karta> vyber() {
        List<Karta> l = karty();
        l.removeIf(k -> !k.vyber);
        return l;
    }

    /**
     * Karty jedné záložky, viz kódy {@link #VSE}, {@link #ULOZENE}, rubriky, témata, {@link Weby#KOD}, {@link Weby#KATEGORIE}
     * a {@link Weby#kod}.
     * Jeden web je od nejnovějších článků, ostatní v pořadí z obnovy.
     */
    List<Karta> zalozka(String kod) {
        if (kod.equals(VSE)) return vyber();
        if (kod.equals(ULOZENE)) return ulozene();
        List<Karta> l = karty();
        if (kod.equals(Weby.KOD)) {
            l.removeIf(k -> k.zalozky.stream().noneMatch(Weby::jeWeb));
            return l;
        }
        if (kod.startsWith(Weby.KATEGORIE)) {
            List<String> kody = Weby.kodyKategorie(weby(), kod);
            l.removeIf(k -> Collections.disjoint(k.zalozky, kody));
            return l;
        }
        l.removeIf(k -> !k.zalozky.contains(kod));
        if (Weby.jeWeb(kod)) l.sort((a, b) -> Long.compare(b.cas, a.cas));
        return l;
    }

    /** Karta ze zpráv nebo uložených článků podle ID, nebo null, když už tam není. */
    Karta karta(String id) {
        for (Karta k : karty()) if (k.id.equals(id)) return k;
        for (Karta k : ulozene()) if (k.id.equals(id)) return k;
        return null;
    }

    /** Články uložené na později, nejnovější první. */
    List<Karta> ulozene() {
        List<Karta> l = new ArrayList<>();
        JSONObject prectene = prectene();
        try {
            JSONArray a = new JSONArray(cti("ulozene.json", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(karta(a.getJSONObject(i)));
        } catch (JSONException e) {
            l.clear();
        }
        for (Karta k : l) k.prectena = jePrectena(prectene, k); // prolistované ne, uložené si chce teprve přečíst
        return l;
    }

    boolean jeUlozena(String id) {
        for (Karta k : ulozene()) if (k.id.equals(id)) return true;
        return false;
    }

    void ulozNaPozdeji(Karta k) throws IOException {
        List<Karta> l = ulozene();
        l.add(0, k);
        zapisUlozene(l);
    }

    void odeberUlozenou(String id) throws IOException {
        List<Karta> l = ulozene();
        l.removeIf(k -> k.id.equals(id));
        zapisUlozene(l);
    }

    private void zapisUlozene(List<Karta> l) throws IOException {
        zapis("ulozene.json", pole(l).toString());
    }

    private static JSONArray pole(List<Karta> karty) throws IOException {
        JSONArray a = new JSONArray();
        try {
            for (Karta k : karty) a.put(json(k));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return a;
    }

    void ulozKarty(List<Karta> karty) throws IOException {
        zapis("karty.json", pole(karty).toString());
    }

    // ---------------------------------------------------------------- záloha nastavení

    /** Nastavení a uložené články do souboru. Bez obrázků a historie čtení. */
    String zaloha() throws IOException {
        try {
            return new JSONObject().put("aplikace", ctx.getPackageName()).put("nastaveni", nastaveni())
                .put("ulozene", pole(ulozene())).toString(2);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Načte soubor ze {@link #zaloha()}, uložené články přidá k současným. Když soubor není v pořádku, nezmění se nic. */
    void nactiZalohu(String obsah) throws IOException {
        try {
            JSONObject o = new JSONObject(obsah);
            if (!ctx.getPackageName().equals(o.getString("aplikace"))) throw new IOException("jiná aplikace");
            List<Karta> l = ulozene();
            JSONArray a = o.getJSONArray("ulozene");
            for (int i = 0; i < a.length(); i++) {
                Karta k = karta(a.getJSONObject(i));
                if (!k.odkaz.matches("https?://.+") || l.stream().anyMatch(x -> x.id.equals(k.id))) continue;
                k.obrazek = ""; // obrázky v záloze nejsou
                l.add(k);
            }
            ulozNastaveni(o.getJSONObject("nastaveni"));
            zapisUlozene(l);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    // ---------------------------------------------------------------- čtení a zápis karet

    private static Karta karta(JSONObject o) throws JSONException {
        Karta k = new Karta();
        k.id = o.getString("id");
        k.titulek = o.getString("titulek");
        k.zdroj = o.getString("zdroj");
        k.odkaz = o.getString("odkaz");
        k.perex = o.getString("perex");
        k.obrazek = o.getString("obrazek");
        k.cas = o.getLong("cas");
        JSONArray jinde = o.getJSONArray("jinde");
        for (int i = 0; i < jinde.length(); i++) {
            Karta j = new Karta();
            j.titulek = jinde.getJSONObject(i).getString("titulek");
            j.zdroj = jinde.getJSONObject(i).getString("zdroj");
            j.odkaz = jinde.getJSONObject(i).getString("odkaz");
            k.jinde.add(j);
        }
        JSONArray zalozky = o.optJSONArray("zalozky"); // verze 3 záložky neměla
        for (int i = 0; zalozky != null && i < zalozky.length(); i++) k.zalozky.add(zalozky.getString(i));
        k.vyber = o.optBoolean("vyber", true);
        return k;
    }

    private static JSONObject json(Karta k) throws JSONException {
        JSONArray jinde = new JSONArray();
        for (Karta j : k.jinde) jinde.put(new JSONObject().put("titulek", j.titulek).put("zdroj", j.zdroj).put("odkaz", j.odkaz));
        return new JSONObject().put("id", k.id).put("titulek", k.titulek).put("zdroj", k.zdroj).put("odkaz", k.odkaz)
            .put("perex", k.perex).put("obrazek", k.obrazek).put("cas", k.cas).put("jinde", jinde)
            .put("zalozky", new JSONArray(k.zalozky)).put("vyber", k.vyber);
    }

    /** Stejná zpráva má v jiné záložce nebo po další obnově jiné ID, když přijde z Googlu i z RSS. Pozná se podle titulku. */
    private static String klic(Karta k) {
        return Zpravy.otisk(Zpravy.zjednodus(k.titulek));
    }

    private static boolean jePrectena(JSONObject prectene, Karta k) {
        return prectene.has(k.id) || prectene.has(klic(k));
    }

    /** Uloží zprávy, které uživatel prolistoval. */
    void oznacProlistovane(List<Karta> karty) {
        long ted = System.currentTimeMillis();
        try {
            JSONObject o = bezStarych(objekt("prolistovane.json"), ted);
            for (Karta k : karty) o.put(klic(k), ted);
            zapis("prolistovane.json", o.toString());
        } catch (JSONException | IOException e) {
            Log.w("ZpravyPlus", "Prolistované zprávy nejdou uložit", e); // karty jen nezešednou
        }
    }

    /** ID a klíče přečtených článků a čas otevření. */
    private JSONObject prectene() {
        return objekt("prectene.json");
    }

    /** @param otevrel uživatel si článek sám otevřel, počítá se i do řazení */
    void oznacPrectenou(String id, boolean otevrel) {
        JSONObject prectene = prectene();
        long ted = System.currentTimeMillis();
        try {
            Karta k = karta(id);
            if (k != null) prectene.put(klic(k), ted);
            if (k != null && otevrel && razeni()) { // i když už ho slyšel nahlas, otevření je zájem
                Zajem z = zajem();
                z.otevrel(k.titulek, k.zdroj, ted);
                ulozZajem(z);
            }
            zapis("prectene.json", bezStarych(prectene, ted).put(id, ted).toString());
        } catch (JSONException | IOException e) {
            Log.w("ZpravyPlus", "Přečtený článek nejde uložit", e); // karta jen nezešedne
        }
    }

    /** Vynechá záznamy, jejichž čas je starší než 7 dní. */
    static JSONObject bezStarych(JSONObject casy, long ted) throws JSONException {
        JSONObject nove = new JSONObject();
        for (Iterator<String> i = casy.keys(); i.hasNext(); ) {
            String s = i.next();
            if (ted - casy.getLong(s) < PLATNOST_MS) nove.put(s, casy.getLong(s));
        }
        return nove;
    }

    // ---------------------------------------------------------------- řazení a upozornění

    /** Co se zatím ví o zájmech uživatele. */
    Zajem zajem() {
        Zajem z = new Zajem();
        JSONObject o = objekt("zajem.json");
        z.otevreno = o.optInt("otevreno");
        z.celkem = o.optDouble("celkem", 0);
        z.slablo = o.optLong("slablo");
        nactiVahy(o.optJSONObject("zdroje"), z.zdroje);
        nactiVahy(o.optJSONObject("slova"), z.slova);
        return z;
    }

    private static void nactiVahy(JSONObject o, Map<String, Double> kam) {
        if (o == null) return;
        for (Iterator<String> i = o.keys(); i.hasNext(); ) {
            String s = i.next();
            kam.put(s, o.optDouble(s, 0));
        }
    }

    private void ulozZajem(Zajem z) throws JSONException, IOException {
        zapis("zajem.json", new JSONObject().put("otevreno", z.otevreno).put("celkem", z.celkem).put("slablo", z.slablo)
            .put("zdroje", new JSONObject(z.zdroje)).put("slova", new JSONObject(z.slova)).toString());
    }

    /** Zapomene přečtené články i to, co se z nich odvodilo pro řazení. */
    void vymazHistorii() {
        new File(ctx.getFilesDir(), "prectene.json").delete();
        new File(ctx.getFilesDir(), "prolistovane.json").delete();
        new File(ctx.getFilesDir(), "zajem.json").delete();
    }

    /** Podle témat titulky, které už uživatel mohl vidět, a kdy naposledy vyšly v seznamu. */
    JSONObject oznamene() {
        return objekt("oznamene.json");
    }

    void ulozOznamene(JSONObject o) {
        try {
            zapis("oznamene.json", o.toString());
        } catch (IOException e) {
            Log.w("ZpravyPlus", "Upozorněné zprávy nejdou uložit", e);
        }
    }

    private JSONObject objekt(String soubor) {
        try {
            return new JSONObject(cti(soubor, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    Map<String, Ulozeny> nahledy() {
        Map<String, Ulozeny> m = new HashMap<>();
        try {
            JSONObject vse = new JSONObject(cti("nahledy.json", "{}"));
            for (Iterator<String> i = vse.keys(); i.hasNext(); ) {
                String id = i.next();
                JSONObject o = vse.getJSONObject(id);
                Ulozeny u = new Ulozeny();
                u.url = o.getString("url");
                u.perex = o.getString("perex");
                u.obrazek = o.getString("obrazek");
                u.cas = o.getLong("cas");
                u.pokusy = o.getInt("pokusy");
                u.hotovy = o.getBoolean("hotovy");
                if (System.currentTimeMillis() - u.cas < PLATNOST_MS) m.put(id, u);
            }
        } catch (JSONException e) {
            m.clear();
        }
        return m;
    }

    /** Uloží náhledy a smaže obrázky, na které už žádný neodkazuje. */
    void ulozNahledy(Map<String, Ulozeny> nahledy) throws IOException {
        JSONObject vse = new JSONObject();
        Set<String> pouzite = new HashSet<>();
        try {
            for (Map.Entry<String, Ulozeny> e : nahledy.entrySet()) {
                Ulozeny u = e.getValue();
                vse.put(e.getKey(), new JSONObject().put("url", u.url).put("perex", u.perex).put("obrazek", u.obrazek)
                    .put("cas", u.cas).put("pokusy", u.pokusy).put("hotovy", u.hotovy));
                pouzite.add(u.obrazek);
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        zapis("nahledy.json", vse.toString());
        for (Karta k : ulozene()) pouzite.add(k.obrazek);
        File[] soubory = slozkaObrazku(ctx).listFiles();
        if (soubory != null) for (File f : soubory) if (!pouzite.contains(f.getName())) f.delete();
    }

    private String cti(String jmeno, String vychozi) {
        try {
            return new String(Files.readAllBytes(new File(ctx.getFilesDir(), jmeno).toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return vychozi;
        }
    }

    private void zapis(String jmeno, String obsah) throws IOException {
        File novy = new File(ctx.getFilesDir(), jmeno + ".novy");
        Files.write(novy.toPath(), obsah.getBytes(StandardCharsets.UTF_8));
        Files.move(novy.toPath(), new File(ctx.getFilesDir(), jmeno).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    // ---------------------------------------------------------------- obrázky

    static File slozkaObrazku(Context ctx) {
        return new File(ctx.getFilesDir(), "obrazky");
    }

    static Uri uriObrazku(String jmeno) {
        return Uri.parse("content://cz.googlenewsplus.obrazky/" + jmeno);
    }

    /** Ořízne obrázek na 16:9, zmenší a uloží. Vrátí jméno souboru, nebo prázdný text, když není použitelný. */
    String ulozObrazek(String id, byte[] data) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth < NEJMENSI_SIRKA || o.outHeight < 100) return "";
        o.inJustDecodeBounds = false;
        for (o.inSampleSize = 1; o.outWidth / (o.inSampleSize * 2) >= SIRKA; ) o.inSampleSize *= 2;
        Bitmap cely = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (cely == null) return "";
        int w = cely.getWidth(), h = cely.getHeight();
        int vyrezW = Math.min(w, h * SIRKA / VYSKA), vyrezH = Math.min(h, w * VYSKA / SIRKA);
        int x = (w - vyrezW) / 2, y = (h - vyrezH) / 3; // u obrázků na výšku bývá to hlavní nahoře
        int cilW = Math.min(SIRKA, vyrezW), cilH = cilW * VYSKA / SIRKA;
        Bitmap maly = Bitmap.createBitmap(cilW, cilH, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(maly);
        c.drawColor(0xFFFFFFFF); // průhledná loga
        c.drawBitmap(cely, new Rect(x, y, x + vyrezW, y + vyrezH), new Rect(0, 0, cilW, cilH),
            new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        File slozka = slozkaObrazku(ctx);
        slozka.mkdirs();
        String jmeno = Zpravy.otisk(id) + ".jpg";
        try (FileOutputStream ven = new FileOutputStream(new File(slozka, jmeno))) {
            maly.compress(Bitmap.CompressFormat.JPEG, 82, ven);
        }
        cely.recycle();
        maly.recycle();
        return jmeno;
    }
}
