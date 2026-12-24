package cz.googlenewsplus;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Jádro aplikace: seznam zpráv z Google Zpráv, adresa článku u vydavatele a náhled (obrázek a začátek článku).
 * Záměrně bez tříd Androidu, aby šlo testovat na PC.
 */
final class Zpravy {

    /** Kód rubriky v RSS Google Zpráv, její název a krátký popisek pod ikonu. HLAVNI je titulní výběr. */
    static final String[][] RUBRIKY = {
        {"HLAVNI", "Hlavní zprávy", "Hlavní"}, {"NATION", "Česko", "Česko"}, {"WORLD", "Svět", "Svět"},
        {"BUSINESS", "Ekonomika", "Byznys"}, {"TECHNOLOGY", "Technologie", "Tech"}, {"SPORTS", "Sport", "Sport"},
        {"SCIENCE", "Věda", "Věda"}, {"ENTERTAINMENT", "Kultura a zábava", "Kultura"},
    };

    /** Začátek kódu záložky s tématem uživatele, za ním je jeho text. */
    static final String TEMA = "T:";

    /** Kolik zpráv má widget a záložka Vše, nejméně kolik ostatní záložky (když tolik zpráv je) a kolik všechny dohromady. */
    static final int MAX_CLANKU = 40, MAX_ZALOZKA = 20, MAX_CELKEM = 120;
    /** Kolik článků jen z webů uživatele. Do {@link #MAX_CELKEM} se nepočítají, dotaz na Google nepotřebují. */
    static final int MAX_WEBY = 300;
    private static final long NEJSTARSI_MS = 3 * 24 * 3600_000L;
    private static final int MAX_PEREX = 320;

    private static final String GOOGLE = "https://news.google.com";
    private static final String VYDANI = "hl=cs&gl=CZ&ceid=CZ:cs";
    /** Odpověď „odmítnout vše“ na dotaz Googlu na cookies. */
    private static final String COOKIE = "SOCS=CAESEwgDEgk0ODE3Nzk3MjQaAmVuIAEaBgiA_LyaBg";
    private static final String IROZHLAS_RSS = "https://www.irozhlas.cz/rss/irozhlas";
    /** Hlavní výběr a rubriky, každá část má jen posledních 20 článků. */
    private static final String[] IROZHLAS_CASTI = {"", "/section/zpravy-domov", "/section/zpravy-svet", "/section/ekonomika",
        "/section/veda-technologie", "/section/kultura", "/section/sport"};
    private static final String PROHLIZEC = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 "
        + "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36 ZpravyPlus/1.0";

    /** Nejmenší odstup dotazů na Google. Rychlejší sled Google odmítá (HTTP 429). */
    private static final long ODSTUP_MS = 1000;
    private static final Object GOOGLE_ZAMEK = new Object();
    private static long posledniDotaz;

    /** Skutečně přenesené bajty (komprimované) od spuštění procesu. */
    static final AtomicLong preneseno = new AtomicLong();

    static final class Clanek {
        String id, titulek, zdroj;
        long cas;
        /** ID všech článků o téže události, podle nich se vyřazují opakované zprávy. */
        final Set<String> pribuzne = new HashSet<>();
        /** Články jiných vydavatelů o téže události. */
        final List<Clanek> jinde = new ArrayList<>();
        /** Kódy všech záložek, do kterých patří. */
        final Set<String> zalozky = new LinkedHashSet<>();
        /** Patří do widgetu a záložky Vše. */
        boolean vyber;
        /** Náhled přímo z RSS vydavatele. Null u zpráv z Googlu, tam se teprve zjišťuje. */
        Nahled nahled;

        /** Není v žádné rubrice ani tématu, jen na webech uživatele. */
        boolean jenZWebu() {
            return zalozky.stream().allMatch(Weby::jeWeb);
        }

        String odkaz() {
            return nahled != null ? nahled.url : GOOGLE + "/rss/articles/" + id + "?oc=5";
        }
    }

    /** Zprávy jedné rubriky, tématu nebo webu. */
    static final class Seznam {
        final String kod;
        final List<Clanek> clanky;

        Seznam(String kod, List<Clanek> clanky) {
            this.kod = kod;
            this.clanky = clanky;
        }
    }

    static final class Nahled {
        /** Adresa článku u vydavatele. */
        String url;
        /** Adresa obrázku, nebo null. */
        String obrazek;
        /** Začátek článku, nebo prázdný text. */
        String perex = "";
    }

    /** Google hlásí příliš mnoho dotazů (HTTP 429). Obnova má hned skončit a zkusit to až příště. */
    static final class PrilisDotazuException extends IOException {
        PrilisDotazuException() {
            super("Google hlásí příliš mnoho dotazů");
        }
    }

    private Zpravy() {
    }

    // ---------------------------------------------------------------- seznam zpráv

    static String nazevZalozky(String kod) {
        for (String[] r : RUBRIKY) if (r[0].equals(kod)) return r[1];
        return kod.startsWith(TEMA) ? kod.substring(TEMA.length()) : kod;
    }

    static String adresaRubriky(String kod) {
        return GOOGLE + ("HLAVNI".equals(kod) ? "/rss?" : "/rss/headlines/section/topic/" + kod + "?") + VYDANI;
    }

    static String adresaTematu(String tema) throws IOException {
        return GOOGLE + "/rss/search?q=" + URLEncoder.encode(Tema.dotaz(tema) + " when:3d", "UTF-8") + "&" + VYDANI;
    }

    /** Stáhne seznam zpráv, po chybě to jednou zkusí znovu. */
    static List<Clanek> seznam(String adresa) throws IOException {
        try {
            return ctiSeznam(stahni(adresa, null, null, null, 4_000_000).data);
        } catch (PrilisDotazuException e) {
            throw e;
        } catch (IOException e) {
            return ctiSeznam(stahni(adresa, null, null, null, 4_000_000).data);
        }
    }

    static List<Clanek> ctiSeznam(byte[] rss) throws IOException {
        List<Clanek> vysledek = new ArrayList<>();
        for (Element e : polozky(rss)) {
            Clanek c = new Clanek();
            c.id = text(e, "guid");
            c.zdroj = text(e, "source");
            c.titulek = text(e, "title");
            if (!c.id.matches("[A-Za-z0-9_-]+") || c.titulek.isEmpty()) continue;
            if (!c.zdroj.isEmpty() && c.titulek.endsWith(" - " + c.zdroj)) {
                c.titulek = c.titulek.substring(0, c.titulek.length() - c.zdroj.length() - 3).trim();
            }
            c.cas = cas(text(e, "pubDate"));
            String skupina = text(e, "description");
            Matcher m = Pattern.compile("/articles/([A-Za-z0-9_-]+)").matcher(skupina);
            while (m.find()) c.pribuzne.add(m.group(1));
            m = Pattern.compile("/articles/([A-Za-z0-9_-]+)[^>]*>(.*?)</a>[^<]*<font[^>]*>(.*?)</font>").matcher(skupina);
            while (m.find()) {
                Clanek j = new Clanek();
                j.id = m.group(1);
                j.titulek = bezEntit(m.group(2)).trim();
                j.zdroj = bezEntit(m.group(3)).trim();
                if (!j.id.equals(c.id) && !j.zdroj.equals(c.zdroj)) c.jinde.add(j);
            }
            vysledek.add(c);
        }
        return vysledek;
    }

    /** Střídavě bere zprávy ze všech seznamů v jejich pořadí, bez opakování, starých zpráv, skrytých zdrojů a slov. */
    static List<Clanek> smichej(List<Seznam> seznamy, List<String> skryteZdroje, List<String> skrytaSlova, long ted) {
        List<Clanek> vysledek = new ArrayList<>();
        Map<String, Clanek> videno = new HashMap<>();
        int nejdelsi = 0;
        for (Seznam s : seznamy) nejdelsi = Math.max(nejdelsi, s.clanky.size());
        for (int i = 0; i < nejdelsi; i++) {
            for (Seznam s : seznamy) {
                if (i >= s.clanky.size()) continue;
                Clanek c = s.clanky.get(i);
                if (ted - c.cas > NEJSTARSI_MS || jeSkryty(c.zdroj, skryteZdroje) || maSlovo(c.titulek, skrytaSlova)) continue;
                String klic = "t:" + zjednodus(c.titulek);
                Clanek stejny = videno.getOrDefault(c.id, videno.get(klic));
                if (stejny != null) {
                    stejny.zalozky.add(s.kod);
                    continue;
                }
                c.zalozky.add(s.kod);
                videno.put(c.id, c);
                videno.put(klic, c);
                for (String p : c.pribuzne) videno.putIfAbsent(p, c);
                vysledek.add(c);
            }
        }
        return vysledek;
    }

    /** Vyjme ze seznamu články jen z webů uživatele a vrátí je. Když v něm nic jiného není, nechá ho být. */
    static List<Clanek> oddelWeby(List<Clanek> clanky) {
        List<Clanek> weby = new ArrayList<>();
        for (Clanek c : clanky) if (c.jenZWebu()) weby.add(c);
        if (weby.size() == clanky.size()) return new ArrayList<>();
        clanky.removeAll(weby);
        return weby;
    }

    /**
     * Prvních {@link #MAX_CLANKU} zpráv je výběr, další se přidávají jen do záložek, které ještě nejsou plné.
     *
     * @param mimoVyber články, které patří jen do záložek
     */
    static List<Clanek> vyber(List<Clanek> clanky, List<Clanek> mimoVyber) {
        List<Clanek> vse = new ArrayList<>(clanky), vysledek = new ArrayList<>();
        vse.addAll(mimoVyber);
        Map<String, Integer> pocty = new HashMap<>();
        int zWebu = 0;
        for (int i = 0; i < vse.size(); i++) {
            Clanek c = vse.get(i);
            c.vyber = i < Math.min(MAX_CLANKU, clanky.size());
            boolean chybi = c.vyber;
            for (String z : c.zalozky) chybi |= pocty.getOrDefault(z, 0) < MAX_ZALOZKA;
            if (!chybi || (c.jenZWebu() ? zWebu >= MAX_WEBY : vysledek.size() - zWebu >= MAX_CELKEM)) continue;
            for (String z : c.zalozky) pocty.merge(z, 1, Integer::sum);
            if (c.jenZWebu()) zWebu++;
            vysledek.add(c);
        }
        return vysledek;
    }

    static boolean jeSkryty(String zdroj, List<String> skryte) {
        String z = zjednodus(zdroj);
        for (String s : skryte) {
            String h = zjednodus(s);
            if (!h.isEmpty() && z.contains(h)) return true;
        }
        return false;
    }

    /** Je v titulku některé ze slov? Slova do tří písmen musí sedět celá, u delších stačí začátek slova (fotbal, fotbalisté). */
    static boolean maSlovo(String titulek, List<String> slova) {
        String t = " " + zjednodus(titulek) + " ";
        for (String s : slova) {
            String h = zjednodus(s);
            if (!h.isEmpty() && t.contains(" " + h + (h.length() <= 3 ? " " : ""))) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- náhled článku

    /** Náhled z RSS iROZHLASu podle titulku, bez jediného dotazu na Google. Null, když tam článek není. */
    static Nahled zIrozhlasu(Clanek c, Map<String, Nahled> irozhlas) {
        return zjednodus(c.zdroj).contains("irozhlas") ? irozhlas.get(zjednodus(c.titulek)) : null;
    }

    /** Obrázek a začátek článku ze stránky vydavatele. {@code irozhlas} je výsledek {@link #irozhlas()}. */
    static Nahled nahled(String url, String titulek, Map<String, Nahled> irozhlas) throws IOException {
        Nahled n = new Nahled();
        if (new URL(url).getHost().endsWith("irozhlas.cz")) {
            // iROZHLAS stahování stránek odmítá, náhled proto jen z jeho vlastního RSS
            n = irozhlas.getOrDefault(bezParametru(url), n);
        } else {
            try {
                Odpoved o = stahni(url, null, null, "</head", 300_000);
                n = ctiNahled(dekoduj(o.data, o.typ), o.url, titulek);
            } catch (HttpException e) {
                // vydavatel stránku nevydal (např. 403): respektovat, zůstane titulek s odkazem
            }
        }
        n.url = url;
        return n;
    }

    /**
     * Neoficiální část: adresy vydavatelů k ID článků. Když ji Google změní, opravuje se jen tady.
     * Na každý článek je potřeba jedna stránka Googlu, adresy se pak zjistí společně jedním dotazem.
     *
     * @return adresy podle ID; články, u kterých to nevyšlo, chybí
     */
    static Map<String, String> adresyVydavatelu(List<String> ids) throws IOException {
        StringBuilder dotazy = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            String stranka;
            try {
                // podpis je až na konci stránky, dřív čtení ukončit nejde
                stranka = new String(stahni(GOOGLE + "/rss/articles/" + ids.get(i), null, COOKIE, null, 3_000_000).data,
                    StandardCharsets.UTF_8);
            } catch (HttpException e) {
                continue;
            }
            String podpis = najdi(stranka, "data-n-a-sg=\"([^\"]+)\""), cas = najdi(stranka, "data-n-a-ts=\"(\\d+)\"");
            if (podpis == null || cas == null) continue;
            String dotaz = "[\"garturlreq\",[[\"X\",\"X\",[\"X\",\"X\"],null,null,1,1,\"US:en\",null,1,null,null,null,null,null,0,1],"
                + "\"X\",\"X\",1,[1,1,1],1,1,null,0,0,null,0],\"" + ids.get(i) + "\"," + cas + ",\"" + podpis + "\"]";
            dotazy.append(dotazy.length() == 0 ? "" : ",").append("[\"Fbv4je\",\"")
                .append(dotaz.replace("\\", "\\\\").replace("\"", "\\\"")).append("\",null,\"").append(i + 1).append("\"]");
        }
        if (dotazy.length() == 0) return new HashMap<>();
        Odpoved o = stahni(GOOGLE + "/_/DotsSplashUi/data/batchexecute",
            "f.req=" + URLEncoder.encode("[[" + dotazy + "]]", "UTF-8"), COOKIE, null, 500_000);
        return ctiAdresy(new String(o.data, StandardCharsets.UTF_8), ids);
    }

    static Map<String, String> ctiAdresy(String odpoved, List<String> ids) {
        Map<String, String> vysledek = new HashMap<>();
        Matcher radek = Pattern.compile("garturlres\\\\\",\\\\\"(.*?)\\\\\".*?\"(\\d+)\"\\]").matcher(odpoved);
        while (radek.find()) {
            Matcher m = Pattern.compile("\\\\+u([0-9a-fA-F]{4})").matcher(radek.group(1));
            StringBuffer b = new StringBuffer();
            while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement("" + (char) Integer.parseInt(m.group(1), 16)));
            String url = m.appendTail(b).toString().replace("\\", "");
            int poradi = Integer.parseInt(radek.group(2)) - 1;
            if (url.matches("https?://.+") && poradi >= 0 && poradi < ids.size()) vysledek.put(ids.get(poradi), url);
        }
        return vysledek;
    }

    static Nahled ctiNahled(String html, String adresaStranky, String titulek) {
        Map<String, String> meta = new HashMap<>();
        Matcher m = Pattern.compile("<meta\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
        while (m.find()) {
            String jmeno = atribut(m.group(), "property"), obsah = atribut(m.group(), "content");
            if (jmeno == null) jmeno = atribut(m.group(), "name");
            if (jmeno != null && obsah != null && !obsah.isBlank()) meta.putIfAbsent(jmeno.toLowerCase(Locale.ROOT), obsah);
        }
        Nahled n = new Nahled();
        n.obrazek = uplnaAdresa(prvni(meta, "og:image", "og:image:url", "og:image:secure_url", "twitter:image"), adresaStranky);
        n.perex = zkrat(prvni(meta, "og:description", "twitter:description", "description"));
        if (zjednodus(n.perex).equals(zjednodus(titulek))) n.perex = "";
        return n;
    }

    /** Náhledy z RSS iROZHLASu podle adresy i podle zjednodušeného titulku. */
    static Map<String, Nahled> irozhlas() throws IOException {
        Map<String, Nahled> vysledek = new HashMap<>();
        for (String cast : IROZHLAS_CASTI) {
            vysledek.putAll(ctiIrozhlas(stahni(IROZHLAS_RSS + cast, null, null, null, 2_000_000).data));
        }
        return vysledek;
    }

    static Map<String, Nahled> ctiIrozhlas(byte[] rss) throws IOException {
        Map<String, Nahled> vysledek = new HashMap<>();
        for (Element e : polozky(rss)) {
            Nahled n = new Nahled();
            n.url = text(e, "link");
            n.perex = zkrat(text(e, "description"));
            NodeList prilohy = e.getElementsByTagName("enclosure");
            if (prilohy.getLength() > 0) n.obrazek = uplnaAdresa(((Element) prilohy.item(0)).getAttribute("url"), n.url);
            vysledek.put(bezParametru(n.url), n);
            vysledek.put(zjednodus(text(e, "title")), n);
        }
        return vysledek;
    }

    // ---------------------------------------------------------------- stahování

    static final class Odpoved {
        byte[] data;
        String typ, url;
    }

    static final class HttpException extends IOException {
        final int kod;

        HttpException(int kod, String url) {
            super("HTTP " + kod + " " + url);
            this.kod = kod;
        }
    }

    /**
     * @param konec malými písmeny; jakmile se v textu objeví, čtení skončí (šetří data)
     * @param strop nejvýš tolik rozbalených bajtů se přečte
     */
    static Odpoved stahni(String adresa, String post, String cookie, String konec, int strop) throws IOException {
        if (!adresa.startsWith(GOOGLE + "/")) return stahniPrimo(adresa, post, cookie, konec, strop);
        synchronized (GOOGLE_ZAMEK) {
            try {
                Thread.sleep(Math.max(0, Math.min(ODSTUP_MS, posledniDotaz + ODSTUP_MS - System.currentTimeMillis())));
                return stahniPrimo(adresa, post, cookie, konec, strop);
            } catch (HttpException e) {
                if (e.kod == 429) throw new PrilisDotazuException();
                throw e;
            } catch (InterruptedException e) {
                throw new IOException(e);
            } finally {
                posledniDotaz = System.currentTimeMillis();
            }
        }
    }

    private static Odpoved stahniPrimo(String adresa, String post, String cookie, String konec, int strop) throws IOException {
        String url = adresa;
        for (int skok = 0; skok < 6; skok++) {
            if (url.startsWith("http://")) url = "https://" + url.substring(7); // nešifrované spojení Android nedovolí
            HttpURLConnection s = (HttpURLConnection) new URL(url).openConnection();
            try {
                s.setConnectTimeout(10_000);
                s.setReadTimeout(12_000);
                s.setInstanceFollowRedirects(false);
                s.setRequestProperty("User-Agent", PROHLIZEC);
                s.setRequestProperty("Accept-Language", "cs");
                s.setRequestProperty("Accept-Encoding", "gzip");
                if (cookie != null && url.startsWith(GOOGLE + "/")) s.setRequestProperty("Cookie", cookie);
                if (post != null) {
                    s.setDoOutput(true);
                    s.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
                    s.getOutputStream().write(post.getBytes(StandardCharsets.UTF_8));
                }
                int kod = s.getResponseCode();
                if (kod >= 300 && kod < 400 && s.getHeaderField("Location") != null) {
                    url = new URL(new URL(url), s.getHeaderField("Location")).toString();
                    if (!url.startsWith("http")) throw new IOException("nepovolené přesměrování " + url);
                    continue;
                }
                if (kod != 200) throw new HttpException(kod, url);
                InputStream vstup = new Pocitadlo(s.getInputStream());
                if ("gzip".equalsIgnoreCase(s.getContentEncoding())) vstup = new GZIPInputStream(vstup);
                Odpoved o = new Odpoved();
                o.data = cti(vstup, konec, strop);
                o.typ = s.getContentType();
                o.url = url;
                return o;
            } finally {
                s.disconnect();
            }
        }
        throw new IOException("příliš mnoho přesměrování " + adresa);
    }

    private static byte[] cti(InputStream vstup, String konec, int strop) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(32_768);
        byte[] blok = new byte[8192];
        String zbytek = "";
        int n;
        while (b.size() < strop && (n = vstup.read(blok)) > 0) {
            b.write(blok, 0, n);
            if (konec == null) continue;
            String okno = zbytek + new String(blok, 0, n, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
            if (okno.contains(konec)) break;
            zbytek = okno.substring(Math.max(0, okno.length() - konec.length()));
        }
        return b.toByteArray();
    }

    private static final class Pocitadlo extends FilterInputStream {
        Pocitadlo(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) preneseno.incrementAndGet();
            return b;
        }

        @Override
        public int read(byte[] b, int od, int delka) throws IOException {
            int n = super.read(b, od, delka);
            if (n > 0) preneseno.addAndGet(n);
            return n;
        }
    }

    // ---------------------------------------------------------------- pomocné

    /** Kódování podle hlavičky, jinak podle značky meta (iDNES a HN používají windows-1250). */
    static String dekoduj(byte[] data, String typ) {
        String jmeno = typ == null ? null : najdi(typ, "(?i)charset=[\"']?([\\w-]+)");
        if (jmeno == null) {
            String zacatek = new String(data, 0, Math.min(data.length, 4096), StandardCharsets.ISO_8859_1);
            jmeno = najdi(zacatek, "(?i)<meta[^>]*charset=[\"']?([\\w-]+)");
        }
        Charset kodovani = StandardCharsets.UTF_8;
        try {
            if (jmeno != null) kodovani = Charset.forName(jmeno);
        } catch (IllegalArgumentException e) {
            // neznámé kódování, zůstane UTF-8
        }
        return new String(data, kodovani);
    }

    static List<Element> polozky(byte[] rss) throws IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            try {
                f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (Exception e) {
                // Android tuto volbu nezná, vnější entity ale nenačítá
            }
            NodeList l = f.newDocumentBuilder().parse(new ByteArrayInputStream(rss)).getElementsByTagName("item");
            List<Element> vysledek = new ArrayList<>();
            for (int i = 0; i < l.getLength(); i++) vysledek.add((Element) l.item(i));
            return vysledek;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("RSS nejde přečíst: " + e.getMessage(), e);
        }
    }

    static String text(Element e, String znacka) {
        NodeList l = e.getElementsByTagName(znacka);
        return l.getLength() == 0 ? "" : l.item(0).getTextContent().trim();
    }

    /** Čas ve tvaru RSS (RFC 1123) nebo ISO 8601, 0 když ho nejde přečíst. */
    static long cas(String s) {
        for (DateTimeFormatter f : new DateTimeFormatter[] {DateTimeFormatter.RFC_1123_DATE_TIME, DateTimeFormatter.ISO_OFFSET_DATE_TIME}) {
            try {
                return ZonedDateTime.parse(s, f).toInstant().toEpochMilli();
            } catch (RuntimeException e) {
                // zkusit další tvar
            }
        }
        return 0;
    }

    static String otisk(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 16; i++) b.append(String.format("%02x", h[i]));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String najdi(String s, String vzor) {
        Matcher m = Pattern.compile(vzor).matcher(s);
        return m.find() ? m.group(1) : null;
    }

    private static String atribut(String znacka, String jmeno) {
        Matcher m = Pattern.compile("(?i)[\\s\"']" + jmeno + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))").matcher(znacka);
        if (!m.find()) return null;
        return bezEntit(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3));
    }

    private static String prvni(Map<String, String> meta, String... jmena) {
        for (String j : jmena) if (meta.containsKey(j)) return meta.get(j);
        return "";
    }

    static String uplnaAdresa(String adresa, String zaklad) {
        if (adresa == null || adresa.isBlank()) return null;
        try {
            String u = new URL(new URL(zaklad), adresa.trim().replace(" ", "%20")).toString();
            return u.startsWith("http://") ? "https://" + u.substring(7) : u.startsWith("https://") ? u : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String bezParametru(String url) {
        return url.replaceAll("[?#].*$", "");
    }

    /** Malá písmena bez diakritiky a interpunkce, pro porovnávání titulků a zdrojů. */
    static String zjednodus(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Čistý text zkrácený na celá slova. */
    static String zkrat(String s) {
        String t = bezEntit(s.replaceAll("<[^>]+>", " ")).replaceAll("[\\s\\u00a0]+", " ").trim();
        if (t.length() <= MAX_PEREX) return t;
        int mezera = t.lastIndexOf(' ', MAX_PEREX);
        return t.substring(0, mezera > 0 ? mezera : MAX_PEREX).replaceAll("[\\s,;:–-]+$", "") + "…";
    }

    private static final Map<String, String> ENTITY = new HashMap<>();

    static {
        String[] e = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ", "bdquo", "„", "ldquo", "“",
            "rdquo", "”", "sbquo", "‚", "lsquo", "‘", "rsquo", "’", "ndash", "–", "mdash", "—", "hellip", "…", "shy", ""};
        for (int i = 0; i < e.length; i += 2) ENTITY.put(e[i], e[i + 1]);
    }

    static String bezEntit(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = Pattern.compile("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(\\w+));").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String nahrada = m.group();
            if (m.group(3) != null) {
                nahrada = ENTITY.getOrDefault(m.group(3), nahrada);
            } else {
                int znak = m.group(1) != null ? Integer.parseInt(m.group(1)) : Integer.parseInt(m.group(2), 16);
                if (Character.isValidCodePoint(znak)) nahrada = new String(Character.toChars(znak));
            }
            m.appendReplacement(b, Matcher.quoteReplacement(nahrada));
        }
        return m.appendTail(b).toString();
    }
}
