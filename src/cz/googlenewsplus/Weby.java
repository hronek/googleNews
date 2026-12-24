package cz.googlenewsplus;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Zprávy přímo z RSS vydavatelů: weby, které si uživatel přidal, a záloha za Google Zprávy, když neodpovídají.
 * Bez tříd Androidu, aby šlo testovat na PC.
 */
final class Weby {
    /** Kód záložky se všemi weby uživatele. Kód jednoho webu má za ním ještě adresu, viz {@link #kod}. */
    static final String KOD = "WEBY";

    /** Začátek kódu záložky s jednou kategorií webů, za ním je její název. */
    static final String KATEGORIE = KOD + "#";

    /** Weby, které aplikace jednou sama přidá do nastavení, ve tvaru pro {@link #kategorie}. Ověřeno 24. 12. 2026. */
    static final String VYCHOZI = """
        Zpravodajství
        https://www.seznamzpravy.cz/rss
        https://ct24.ceskatelevize.cz/rss/hlavni-zpravy
        https://www.novinky.cz/rss
        https://servis.idnes.cz/rss.aspx?c=zpravodaj
        https://denikn.cz/feed/

        Technologie
        https://www.svetandroida.cz/feed/
        https://smartmania.cz/feed/
        https://www.root.cz/rss/zpravicky/
        https://www.lupa.cz/rss/clanky/
        https://servis.idnes.cz/rss.aspx?c=technet
        https://tech.hn.cz/?m=rss
        https://www.cnews.cz/rss/clanky/
        https://mobilenet.cz/rss
        https://www.letemsvetemapplem.eu/feed/
        https://www.zive.cz/rss/sc-47/""";

    /** Záloha za Google: rubrika, zdroj a jeho RSS. Ověřeno 23. 12. 2026. */
    private static final String[][] ZALOHA = {
        {"HLAVNI", "ČT24", "https://ct24.ceskatelevize.cz/rss/hlavni-zpravy"},
        {"HLAVNI", "Seznam Zprávy", "https://www.seznamzpravy.cz/rss"},
        {"HLAVNI", "Novinky", "https://www.novinky.cz/rss"},
        {"HLAVNI", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=zpravodaj"},
        {"NATION", "ČT24", "https://ct24.ceskatelevize.cz/rss/domaci"},
        {"NATION", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=domaci"},
        {"NATION", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/zpravy-domov"},
        {"WORLD", "ČT24", "https://ct24.ceskatelevize.cz/rss/svet"},
        {"WORLD", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=zahranicni"},
        {"WORLD", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/zpravy-svet"},
        {"BUSINESS", "ČT24", "https://ct24.ceskatelevize.cz/rss/ekonomika"},
        {"BUSINESS", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=ekonomikah"},
        {"BUSINESS", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/ekonomika"},
        {"TECHNOLOGY", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=technet"},
        {"TECHNOLOGY", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/veda-technologie"},
        {"SPORTS", "Sport.cz", "https://www.sport.cz/rss"},
        {"SPORTS", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=sport"},
        {"SPORTS", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/sport"},
        {"SCIENCE", "ČT24", "https://ct24.ceskatelevize.cz/rss/veda"},
        {"SCIENCE", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/veda-technologie"},
        {"ENTERTAINMENT", "ČT24", "https://ct24.ceskatelevize.cz/rss/kultura"},
        {"ENTERTAINMENT", "iDNES.cz", "https://servis.idnes.cz/rss.aspx?c=kultura"},
        {"ENTERTAINMENT", "iROZHLAS", "https://www.irozhlas.cz/rss/irozhlas/section/kultura"},
    };

    private Weby() {
    }

    static String kod(String adresa) {
        return KOD + ":" + adresa;
    }

    /** Patří kód záložce Moje weby, ať už celé, kategorii, nebo jednomu webu? */
    static boolean jeWeb(String kodZalozky) {
        return kodZalozky.equals(KOD) || kodZalozky.startsWith(KOD + ":") || kodZalozky.startsWith(KATEGORIE);
    }

    /** Je řádek z nastavení název kategorie? Adresa má vždycky tečku. */
    static boolean jeKategorie(String radek) {
        return !radek.isBlank() && !radek.contains(".") && !radek.contains("://");
    }

    /**
     * Adresy podle kategorií, obojí v pořadí z nastavení. Název kategorie je na řádku nad svými adresami, adresy před první
     * kategorií mají místo názvu prázdný text. Opakovaná adresa platí jen poprvé.
     */
    static Map<String, List<String>> kategorie(String weby) {
        Map<String, List<String>> vysledek = new LinkedHashMap<>();
        vysledek.put("", new ArrayList<>());
        Set<String> videno = new HashSet<>();
        String kategorie = "";
        for (String radek : weby.split("\n")) {
            String r = radek.trim();
            if (jeKategorie(r)) {
                kategorie = r;
                vysledek.putIfAbsent(r, new ArrayList<>());
            } else if (!r.isEmpty() && videno.add(r)) vysledek.get(kategorie).add(r);
        }
        return vysledek;
    }

    /** Opak {@link #kategorie}: text do nastavení, kategorie oddělené prázdným řádkem. */
    static String text(Map<String, List<String>> kategorie) {
        List<String> casti = new ArrayList<>();
        for (Map.Entry<String, List<String>> k : kategorie.entrySet()) {
            casti.add((k.getKey() + "\n" + String.join("\n", k.getValue())).trim());
        }
        casti.remove(""); // žádný web bez kategorie
        return String.join("\n\n", casti);
    }

    /** Všechny adresy z nastavení bez kategorií. */
    static List<String> adresy(String weby) {
        List<String> l = new ArrayList<>();
        kategorie(weby).values().forEach(l::addAll);
        return l;
    }

    /** Přesune nezařazené weby, které jsou ve {@link #VYCHOZI}, do jejich kategorií. @param pridat přidat i ty, které chybí */
    static String zarad(String weby, boolean pridat) {
        Map<String, List<String>> vysledek = kategorie(weby);
        for (Map.Entry<String, List<String>> k : kategorie(VYCHOZI).entrySet()) {
            for (String a : k.getValue()) {
                if (vysledek.get("").remove(a) || pridat) vysledek.computeIfAbsent(k.getKey(), x -> new ArrayList<>()).add(a);
            }
        }
        return text(vysledek);
    }

    /** Kódy a názvy do výběru v záložce Moje weby: nezařazené weby, pak každá kategorie a za ní její weby. */
    static Map<String, String> nabidka(String weby, Map<String, String> znameNazvy) {
        Map<String, String> vysledek = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> k : kategorie(weby).entrySet()) {
            if (!k.getKey().isEmpty() && !k.getValue().isEmpty()) vysledek.put(KATEGORIE + k.getKey(), k.getKey());
            vysledek.putAll(nazvy(k.getValue(), znameNazvy)); // stejné názvy v různých kategoriích rozliší kategorie
        }
        return vysledek;
    }

    /** Kódy webů v kategorii podle kódu její záložky. */
    static List<String> kodyKategorie(String weby, String kodZalozky) {
        return kategorie(weby).getOrDefault(kodZalozky.substring(KATEGORIE.length()), List.of()).stream().map(Weby::kod).toList();
    }

    /** Kódy a názvy webů ve stejném pořadí. Bez známého názvu poslouží doména, dva stejné názvy rozliší adresa. */
    static Map<String, String> nazvy(List<String> adresy, Map<String, String> zname) {
        List<String> nazvy = new ArrayList<>();
        for (String a : adresy) nazvy.add(zname.getOrDefault(a, domena(a)));
        Map<String, String> vysledek = new LinkedHashMap<>();
        for (int i = 0; i < nazvy.size(); i++) {
            String n = nazvy.get(i), a = adresy.get(i);
            vysledek.put(kod(a), Collections.frequency(nazvy, n) == 1 ? n : n + ", " + a.replaceFirst("(?i)^https?://(www\\.)?", ""));
        }
        return vysledek;
    }

    /** Vybrané rubriky a témata bez Googlu. Weby, které neodpoví, se vynechají. */
    static List<Zpravy.Seznam> zaloha(Collection<String> rubriky, List<String> temata) {
        List<Zpravy.Seznam> seznamy = new ArrayList<>();
        List<Zpravy.Clanek> vse = new ArrayList<>();
        Map<String, List<Zpravy.Clanek>> stazene = new LinkedHashMap<>();
        for (String[] z : ZALOHA) {
            // témata se hledají i v hlavních zprávách, když je uživatel nemá mezi rubrikami
            if (!rubriky.contains(z[0]) && (temata.isEmpty() || !z[0].equals("HLAVNI"))) continue;
            try {
                if (!stazene.containsKey(z[2])) stazene.put(z[2], stahni(z[2], z[1]));
            } catch (IOException e) {
                continue;
            }
            List<Zpravy.Clanek> clanky = stazene.get(z[2]);
            vse.addAll(clanky);
            if (rubriky.contains(z[0])) seznamy.add(new Zpravy.Seznam(z[0], clanky));
        }
        for (String t : temata) seznamy.add(new Zpravy.Seznam(Zpravy.TEMA + t, Tema.zRss(vse, t)));
        return seznamy;
    }

    /** @param zdroj název vydavatele, null = podle názvu v RSS */
    static List<Zpravy.Clanek> stahni(String adresa, String zdroj) throws IOException {
        List<Zpravy.Clanek> l = cti(Zpravy.stahni(adresa, null, null, null, 4_000_000).data, adresa, zdroj);
        if (l.isEmpty()) throw new IOException("v RSS nejsou žádné články: " + adresa);
        return l;
    }

    static List<Zpravy.Clanek> cti(byte[] rss, String adresa, String zdroj) throws IOException {
        List<Zpravy.Clanek> vysledek = new ArrayList<>();
        for (Element e : Zpravy.polozky(rss)) {
            Zpravy.Clanek c = new Zpravy.Clanek();
            c.titulek = Zpravy.bezEntit(Zpravy.text(e, "title")).trim();
            c.zdroj = zdroj != null ? zdroj : nazev(e.getParentNode(), adresa);
            c.nahled = new Zpravy.Nahled();
            c.nahled.url = bezMereni(Zpravy.uplnaAdresa(Zpravy.text(e, "link"), adresa));
            if (c.titulek.isEmpty() || c.nahled.url == null) continue;
            c.id = "rss" + Zpravy.otisk(c.nahled.url);
            c.nahled.obrazek = Zpravy.uplnaAdresa(obrazek(e), adresa);
            c.nahled.perex = Zpravy.zkrat(Zpravy.text(e, "description"));
            if (Zpravy.zjednodus(c.nahled.perex).equals(Zpravy.zjednodus(c.titulek))) c.nahled.perex = "";
            c.cas = Zpravy.cas(Zpravy.text(e, "pubDate"));
            if (c.cas == 0) c.cas = Zpravy.cas(Zpravy.text(e, "dc:date"));
            if (c.cas == 0) c.cas = System.currentTimeMillis(); // web čas neuvádí, jinak by se zahodil jako starý
            vysledek.add(c);
        }
        return vysledek;
    }

    /** Každý web píše obrázek jinak: enclosure, media:content, media:thumbnail, szn:image, nebo jen v textu. */
    private static String obrazek(Element e) {
        for (String znacka : new String[] {"enclosure", "media:content", "media:thumbnail"}) {
            NodeList l = e.getElementsByTagName(znacka);
            for (int i = 0; i < l.getLength(); i++) {
                Element o = (Element) l.item(i);
                String typ = o.getAttribute("type") + o.getAttribute("medium");
                if (!o.getAttribute("url").isEmpty() && (typ.isEmpty() || typ.contains("image"))) return o.getAttribute("url");
            }
        }
        if (!Zpravy.text(e, "szn:url").isEmpty()) return Zpravy.text(e, "szn:url");
        Matcher m = Pattern.compile("(?i)<img\\b[^>]*?\\ssrc=[\"']([^\"']+)")
            .matcher(Zpravy.text(e, "content:encoded") + Zpravy.text(e, "description"));
        return m.find() ? Zpravy.bezEntit(m.group(1)) : null;
    }

    /** Název webu z hlavičky RSS bez dovětku („Root.cz - články“), jinak doména. */
    private static String nazev(Node kanal, String adresa) {
        for (Node n = kanal.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!"title".equals(n.getNodeName())) continue;
            String s = n.getTextContent().trim().split("\\s+[-–—|:]\\s+|:\\s")[0].trim();
            if (!s.isEmpty()) return s;
        }
        return domena(adresa);
    }

    static String domena(String adresa) {
        try {
            return new URL(adresa).getHost().replaceFirst("^www\\.", "");
        } catch (IOException e) {
            return adresa;
        }
    }

    /** Doplní https:// a ověří tvar adresy. Null, když to adresa není. */
    static String adresa(String radek) {
        String a = radek.trim();
        if (!a.matches("(?i)https?://.*")) a = "https://" + a;
        return a.matches("(?i)https?://[^\\s/.]+(\\.[^\\s/.]+)+(/\\S*)?") ? a : null;
    }

    /** Adresa bez značek pro měření návštěvnosti, které si weby do RSS přidávají. */
    static String bezMereni(String url) {
        if (url == null) return null;
        return url.replaceAll("#utm_.*$", "").replaceAll("(?<=[?&])utm_[^&#]*&?", "").replaceAll("[?&](?=#|$)", "");
    }
}
