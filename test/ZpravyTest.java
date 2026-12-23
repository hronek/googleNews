package cz.googlenewsplus;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Testy jádra na PC. Bez parametru jen uložené vzorky, s parametrem „zive“ i 40 skutečných článků. */
public final class ZpravyTest {
    private static int chyb;

    public static void main(String[] args) throws Exception {
        seznam();
        michani();
        slova();
        vyber();
        weby();
        zajem();
        adresa();
        nahledy();
        irozhlas();
        if (args.length > 0 && args[0].equals("zive")) zive();
        System.out.println(chyb == 0 ? "VŠE V POŘÁDKU" : "CHYB: " + chyb);
        System.exit(chyb == 0 ? 0 : 1);
    }

    private static void ma(String co, Object cekam, Object je) {
        boolean ok = cekam.equals(je);
        if (!ok) chyb++;
        System.out.println((ok ? "ok    " : "CHYBA ") + co + (ok ? "" : "\n      čekám: " + cekam + "\n      je:    " + je));
    }

    private static String polozka(String id, String titulek, String zdroj, String cas, String popis) {
        return "<item><title>" + titulek + " - " + zdroj + "</title><guid isPermaLink=\"false\">" + id + "</guid><pubDate>" + cas
            + "</pubDate><description>" + popis + "</description><source url=\"https://x.cz\">" + zdroj + "</source></item>";
    }

    private static List<Zpravy.Clanek> rss(String... polozky) throws Exception {
        return Zpravy.ctiSeznam(("<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss><channel><title>Zprávy</title>"
            + String.join("", polozky) + "</channel></rss>").getBytes(StandardCharsets.UTF_8));
    }

    private static final String CAS = "Wed, 23 Dec 2026 10:00:00 GMT";
    private static final long TED = 1798020000000L + 3_600_000;

    private static void seznam() throws Exception {
        List<Zpravy.Clanek> l = rss(polozka("CBMi_a-1", "„Příliš“ žluťoučký – kůň &amp; spol.", "Seznam Zprávy", CAS,
            odkaz("CBMi_a-1", "„Příliš“ žluťoučký – kůň", "Seznam Zprávy") + odkaz("CBMi_b-2", "Kůň &amp;amp; jiní", "TN.cz")
                + odkaz("CBMi_c-3", "Ještě jednou", "Seznam Zprávy")));
        ma("RSS: počet", 1, l.size());
        ma("RSS: titulek bez zdroje", "„Příliš“ žluťoučký – kůň & spol.", l.get(0).titulek);
        ma("RSS: zdroj", "Seznam Zprávy", l.get(0).zdroj);
        ma("RSS: čas", 1798020000000L, l.get(0).cas);
        ma("RSS: příbuzné články", Set.of("CBMi_a-1", "CBMi_b-2", "CBMi_c-3"), l.get(0).pribuzne);
        ma("RSS: jinde bez sebe a téhož zdroje", 1, l.get(0).jinde.size());
        Zpravy.Clanek j = l.get(0).jinde.get(0);
        ma("RSS: jinde titulek a zdroj", "CBMi_b-2 | Kůň & jiní | TN.cz", j.id + " | " + j.titulek + " | " + j.zdroj);
    }

    /** Jeden článek ze skupiny, přesně jak ho posílá Google. */
    private static String odkaz(String id, String titulek, String zdroj) {
        return "&lt;li&gt;&lt;a href=\"https://news.google.com/rss/articles/" + id + "?oc=5\" target=\"_blank\"&gt;" + titulek
            + "&lt;/a&gt;&amp;nbsp;&amp;nbsp;&lt;font color=\"#6f6f6f\"&gt;" + zdroj + "&lt;/font&gt;&lt;/li&gt;";
    }

    private static void slova() {
        ma("skrytá slova: začátek delšího slova", true, Zpravy.maSlovo("Čeští fotbalisté slaví", List.of("Fotbal")));
        ma("skrytá slova: krátké jen celé", false, Zpravy.maSlovo("Muž byl odsouzen", List.of("ODS")));
        ma("skrytá slova: krátké celé", true, Zpravy.maSlovo("Sněm ODS: volba", List.of("ods")));
        ma("skrytá slova: ne uprostřed slova", false, Zpravy.maSlovo("Minifotbal", List.of("fotbal")));
        ma("skrytá slova: víc slov", true, Zpravy.maSlovo("Nová Ulice: co bude", List.of("", "nová ulice")));
    }

    private static void michani() throws Exception {
        List<Zpravy.Clanek> a = rss(polozka("a1", "První", "iDNES.cz", CAS, "/articles/b1"), polozka("a2", "Druhá", "Novinky", CAS, ""),
            polozka("a3", "Stará", "ČT24", "Wed, 09 Dec 2026 10:00:00 GMT", ""));
        List<Zpravy.Clanek> b = rss(polozka("b1", "První jinak", "ČT24", CAS, ""), polozka("b2", "PRVNÍ!", "ČT24", CAS, ""),
            polozka("b3", "Třetí", "ČT24", CAS, ""), polozka("b4", "Počasí na víkend", "ČT24", CAS, ""));
        StringBuilder s = new StringBuilder();
        for (Zpravy.Clanek c : Zpravy.smichej(List.of(new Zpravy.Seznam("A", a), new Zpravy.Seznam("B", b)), List.of("novinky", ""), List.of("počasí"), TED)) {
            s.append(c.id).append(c.zalozky).append(' ');
        }
        ma("míchání: bez opakování, starých a skrytých, záložky obou seznamů", "a1[A, B] b3[B] ", s.toString());
    }

    private static List<Zpravy.Clanek> mnoho(String zacatek, int pocet) {
        List<Zpravy.Clanek> l = new ArrayList<>();
        for (int i = 0; i < pocet; i++) {
            Zpravy.Clanek c = new Zpravy.Clanek();
            c.id = c.titulek = zacatek + i;
            c.zdroj = "X";
            c.cas = TED;
            l.add(c);
        }
        return l;
    }

    private static void vyber() {
        List<Zpravy.Seznam> s = new ArrayList<>();
        for (String k : List.of("A", "B", "C")) s.add(new Zpravy.Seznam(k, mnoho(k, 70)));
        List<Zpravy.Clanek> l = Zpravy.vyber(Zpravy.smichej(s, List.of(), List.of(), TED));
        ma("výběr: 40 do Vše, 20 do každé záložky", "60 40 20", l.size() + " " + l.stream().filter(c -> c.vyber).count()
            + " " + l.stream().filter(c -> c.zalozky.contains("C")).count());
        ma("výběr: jediná rubrika", 40, Zpravy.vyber(Zpravy.smichej(s.subList(0, 1), List.of(), List.of(), TED)).size());
        s.clear();
        for (int i = 0; i < 12; i++) s.add(new Zpravy.Seznam("R" + i, mnoho("r" + i + "x", 70)));
        ma("výběr: strop dohromady", Zpravy.MAX_CELKEM, Zpravy.vyber(Zpravy.smichej(s, List.of(), List.of(), TED)).size());
    }

    private static void zajem() {
        Zajem z = new Zajem();
        List<Zpravy.Clanek> l = mnoho("Zpráva číslo ", 60);
        l.get(30).titulek = "Hokejisté Komety porazili Spartu";
        l.get(50).titulek = "Hokejová Kometa slaví";
        l.get(20).zdroj = "Root.cz";
        for (int i = 0; i < Zajem.ZACATEK - 1; i++) z.otevrel("Hokejisté Komety zase vyhráli", "Root.cz", TED);
        ma("řazení: málo přečtených nic nemění", l, z.serad(l));
        z.otevrel("Hokej", "X", TED);
        List<Zpravy.Clanek> s = z.serad(l);
        ma("řazení: nic se neztratí", new java.util.HashSet<>(l), new java.util.HashSet<>(s));
        // třicátá předběhne jen devět zpráv, desátou z nich je dvacátá, která se sama posunula
        ma("řazení: zajímavé nahoru, nejvýš o 10 míst", "10 21 40", s.indexOf(l.get(20)) + " " + s.indexOf(l.get(30)) + " " + s.indexOf(l.get(50)));
        int nejvic = 0;
        for (Zpravy.Clanek c : l) nejvic = Math.max(nejvic, Math.abs(l.indexOf(c) - s.indexOf(c)));
        ma("řazení: nikdo se neposune o víc", true, nejvic <= Zajem.POSUN);
        ma("řazení: společný základ slov", "[hokej, komet]", Zajem.zaklady("Hokejisté Komety 2026 podle").toString());
        double vaha = z.zdroje.get("root cz");
        z.otevrel("Jiné", "X", TED + 30 * 24 * 3600_000L);
        ma("řazení: zájem po měsíci slábne", true, z.zdroje.get("root cz") < vaha * 0.5);
    }

    private static void weby() throws Exception {
        String rss = "<?xml version=\"1.0\" encoding=\"windows-1250\"?><rss xmlns:media=\"m\" xmlns:szn=\"s\" xmlns:dc=\"d\"><channel>"
            + "<image><title>Logo</title></image><title>Příklad.cz - články</title>"
            + "<item><title>Brněnské Vánoce</title><link>https://p.cz/1?id=5&amp;utm_source=rss&amp;utm_medium=x</link><description>&lt;p&gt;Text &lt;b&gt;tučně&lt;/b&gt;&lt;/p&gt;</description>"
            + "<pubDate>Wed, 23 Dec 2026 11:00:00 +0100</pubDate><enclosure url=\"https://p.cz/zvuk.mp3\" type=\"audio/mpeg\"/><enclosure url=\"https://p.cz/1.jpg\" type=\"image/jpeg\"/></item>"
            + "<item><title>Druhý</title><link>https://p.cz/2#utm_source=rss</link><dc:date>2026-12-23T10:00:00Z</dc:date><media:content url=\"//p.cz/2.jpg\"/></item>"
            + "<item><title>Třetí</title><link>/3</link><pubDate>včera</pubDate><description>V Brně</description><szn:image><szn:url>https://p.cz/3.jpg?a=1&amp;b=2</szn:url></szn:image></item>"
            + "<item><title>Čtvrtý</title><link>https://p.cz/4?a=1&amp;utm_x=2#kotva</link><description>&lt;img class='x' src='https://p.cz/4.jpg'&gt;</description></item>"
            + "<item><title></title><link>https://p.cz/5</link></item></channel></rss>";
        List<Zpravy.Clanek> l = Weby.cti(rss.getBytes(Charset.forName("windows-1250")), "https://p.cz/rss", null);
        ma("RSS webu: počet, zdroj", "4 Příklad.cz", l.size() + " " + l.get(0).zdroj);
        ma("RSS webu: adresy bez měření", "https://p.cz/1?id=5 https://p.cz/2 https://p.cz/3 https://p.cz/4?a=1#kotva",
            String.join(" ", l.stream().map(c -> c.nahled.url).toList()));
        ma("RSS webu: obrázky", "https://p.cz/1.jpg https://p.cz/2.jpg https://p.cz/3.jpg?a=1&b=2 https://p.cz/4.jpg",
            String.join(" ", l.stream().map(c -> c.nahled.obrazek).toList()));
        ma("RSS webu: popis bez značek", "Text tučně", l.get(0).nahled.perex);
        ma("RSS webu: čas", "1798020000000 1798020000000 true", l.get(0).cas + " " + l.get(1).cas + " " + (l.get(2).cas > 0));
        ma("RSS webu: odkaz a ID", "https://p.cz/1?id=5 true", l.get(0).odkaz() + " " + l.get(0).id.matches("rss[0-9a-f]{32}"));
        ma("záloha: téma i skloňované", 2, Weby.kTematu(l, "Brno").size());
        ma("záloha: všechna slova tématu", 0, Weby.kTematu(l, "Brno fotbal").size());
        ma("adresa webu", "https://root.cz/rss http://x.cz null null", Weby.adresa(" root.cz/rss") + " " + Weby.adresa("http://x.cz")
            + " " + Weby.adresa("jen text") + " " + Weby.adresa("nic"));
    }

    private static void adresa() {
        List<String> ids = List.of("a", "b", "c");
        ma("adresy vydavatelů: pořadí, znaky, vadný odkaz", new java.util.TreeMap<>(Map.of("c", "https://www.idnes.cz/a.A26_1?x=1&y=2", "a", "https://ct24.cz/1")),
            new java.util.TreeMap<>(Zpravy.ctiAdresy(")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://www.idnes.cz/a.A26_1?x\\\\u003d1\\\\u0026y\\\\u003d2\\\",1]\",null,null,null,\"3\"],"
                + "[\"wrb.fr\",\"Fbv4je\",null,null,null,[3],\"2\"],"
                + "[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://ct24.cz/1\\\",1]\",null,null,null,\"1\"],[\"di\",12]]", ids)));
        ma("adresy vydavatelů: změna u Googlu nevadí", Map.of(), Zpravy.ctiAdresy(")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",null]]", ids));
    }

    private static void nahledy() {
        String html = "<html><head><meta charset=\"windows-1250\"><meta property=\"og:image\" content=\"//img.cz/a b.jpg?x=1&amp;y=2\">"
            + "<META content='Žluťoučký kůň &bdquo;úpěl&ldquo; &#271;ábelské ódy.' name='description'></head>";
        String text = Zpravy.dekoduj(html.getBytes(Charset.forName("windows-1250")), "text/html");
        Zpravy.Nahled n = Zpravy.ctiNahled(text, "https://www.x.cz/clanek", "Titulek");
        ma("náhled: windows-1250 a entity", "Žluťoučký kůň „úpěl“ ďábelské ódy.", n.perex);
        ma("náhled: adresa obrázku", "https://img.cz/a%20b.jpg?x=1&y=2", n.obrazek);

        n = Zpravy.ctiNahled(Zpravy.dekoduj("<meta property=og:description content=\"Příliš\"><meta name=\"twitter:image\" content=\"http://i.cz/1.png\">"
            .getBytes(StandardCharsets.UTF_8), "text/html; charset=utf-8"), "https://www.x.cz/", "Příliš!");
        ma("náhled: perex stejný jako titulek se vynechá", "", n.perex);
        ma("náhled: záložní obrázek přes https", "https://i.cz/1.png", n.obrazek);

        String dlouhy = Zpravy.zkrat("slovo ".repeat(100));
        ma("zkrácení na celá slova", true, dlouhy.length() <= 321 && dlouhy.endsWith("slovo…"));
    }

    private static void irozhlas() throws Exception {
        Map<String, Zpravy.Nahled> m = Zpravy.ctiIrozhlas(("<rss><channel><item><title>Co říká kritička?</title><link>https://www.irozhlas.cz/a_1</link>"
            + "<description>Začátek.</description><enclosure url=\"https://www.irozhlas.cz/o.JPG?itok=1\"/></item></channel></rss>").getBytes(StandardCharsets.UTF_8));
        ma("iROZHLAS podle titulku", "Začátek.", m.get("co rika kriticka").perex);
        ma("iROZHLAS podle adresy", "https://www.irozhlas.cz/o.JPG?itok=1", m.get("https://www.irozhlas.cz/a_1").obrazek);
    }

    private static void zive() throws Exception {
        long t = System.nanoTime();
        List<Zpravy.Seznam> seznamy = new ArrayList<>();
        for (String r : new String[] {"HLAVNI", "NATION", "WORLD", "TECHNOLOGY"}) seznamy.add(new Zpravy.Seznam(r, Zpravy.seznam(Zpravy.adresaRubriky(r))));
        seznamy.add(new Zpravy.Seznam(Zpravy.TEMA + "Brno", Zpravy.seznam(Zpravy.adresaTematu("Brno"))));
        ma("živě: téma vrací zprávy", true, !seznamy.get(4).clanky.isEmpty());
        List<Zpravy.Clanek> vyber = Zpravy.smichej(seznamy, List.of(), List.of(), System.currentTimeMillis()).subList(0, 40);
        // u rubriky Technologie a u témat Google skupiny neposílá
        List<Zpravy.Clanek> cesko = seznamy.get(1).clanky;
        ma("živě: aspoň polovina zpráv z Česka má články jinde", true, cesko.stream().filter(c -> !c.jinde.isEmpty()).count() * 2 >= cesko.size());
        long seznamKb = Zpravy.preneseno.get() / 1024;
        Map<String, Zpravy.Nahled> ir = Zpravy.irozhlas();
        ExecutorService ex = Executors.newFixedThreadPool(6);
        List<Future<Zpravy.Nahled>> prace = new ArrayList<>();
        for (int i = 0; i < vyber.size(); i += 8) {
            List<Zpravy.Clanek> skupina = vyber.subList(i, Math.min(vyber.size(), i + 8));
            List<String> ids = new ArrayList<>();
            for (Zpravy.Clanek c : skupina) if (Zpravy.zIrozhlasu(c, ir) == null) ids.add(c.id);
            Map<String, String> adresy = Zpravy.adresyVydavatelu(ids);
            for (Zpravy.Clanek c : skupina) {
                Zpravy.Nahled hotovy = Zpravy.zIrozhlasu(c, ir);
                prace.add(ex.submit(() -> hotovy != null ? hotovy : Zpravy.nahled(adresy.get(c.id), c.titulek, ir)));
            }
        }
        int obr = 0, perex = 0;
        for (int i = 0; i < vyber.size(); i++) {
            String stav;
            try {
                Zpravy.Nahled n = prace.get(i).get();
                if (n.obrazek != null) obr++;
                if (n.perex.length() >= 40) perex++;
                stav = (n.obrazek != null ? "O" : "-") + (n.perex.length() >= 40 ? "P" : "-") + " " + n.perex;
            } catch (Exception e) {
                stav = "!! " + e.getCause();
            }
            System.out.printf("   %-18.18s %.110s%n", vyber.get(i).zdroj, stav);
        }
        ex.shutdown();
        int n = vyber.size();
        System.out.printf("živě: %d článků, obrázek %d, začátek článku %d, %.1f s, přeneseno %d kB (z toho seznamy %d kB)%n",
            n, obr, perex, (System.nanoTime() - t) / 1e9, Zpravy.preneseno.get() / 1024, seznamKb);
        ma("živě: 40 článků", 40, n);
        ma("živě: obrázek aspoň u 90 %", true, obr >= 0.9 * n);
        ma("živě: začátek článku aspoň u 90 %", true, perex >= 0.9 * n);
    }
}
