package cz.googlenewsplus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pozná, které články jsou opravdu o tématu uživatele. Google totiž hledá volně v celém textu a k Písku přidá i pláže.
 * Bez tříd Androidu, aby šlo testovat na PC.
 */
final class Tema {
    /** Úrovně hledání od nejužší: celé téma v titulku tak, jak je napsané; v titulku i skloňované; kdekoli v článku; volně. */
    static final int PRESNE = 1, TITULEK = 2, CLANEK = 3, VOLNE = 4;
    private static final Pattern S_UROVNI = Pattern.compile("(.*\\S)\\s*\\((\\d)\\)");
    private static final String KONCOVKY = "(|a|e|i|o|u|y|em|um|om|ou|ech|ich|ach|ami|ovi|ove|eho|emu|ym|ych|ymi)";

    /** Jedno slovo tématu ve všech pádech, bez diakritiky a malými písmeny. */
    private static final class Slovo {
        final Pattern jmeno, pridavne;

        /** @param presne jen tak, jak je napsané, bez skloňování */
        Slovo(String slovo, boolean presne) {
            if (presne) {
                jmeno = Pattern.compile(Zpravy.zjednodus(slovo));
                pridavne = Pattern.compile("(?!)"); // nikdy
                return;
            }
            String s = Zpravy.zjednodus(slovo), zaklad = s.length() < 4 ? s : s.replaceAll("[aeiouy]$", "");
            StringBuilder j = new StringBuilder(zaklad), p = new StringBuilder(zaklad);
            if (s.length() >= 4) j.append(zaklad.length() < 4 ? KONCOVKY : "\\w*"); // auto není autor
            if (s.length() >= 4 && !zaklad.equals(s) && zaklad.matches(".*[hgk]")) { // Praha: Praze, pražský
                String mekky = zaklad.substring(0, zaklad.length() - 1) + (zaklad.endsWith("k") ? "c" : "z");
                j.append('|').append(mekky).append("(e|i|ich)");
                p.append('|').append(mekky);
            }
            Matcher m = Pattern.compile("(\\w{2,})e([^aeiouy])").matcher(s);
            if (m.matches()) j.append('|').append(m.group(1)).append(m.group(2)).append(KONCOVKY); // Písek: Písku, Plzeň: Plzni
            if (s.length() >= 4 && s.endsWith("ek")) p.append('|').append(s, 0, s.length() - 1).append('c'); // Písek: písecký
            jmeno = Pattern.compile(j.toString());
            pridavne = Pattern.compile("(" + p + ")\\w{0,4}(?<=[sc]k)(y|a|e|eho|emu|ou|ych|ym|ymi|ej)");
        }
    }

    private Tema() {
    }

    /** Téma bez úrovně hledání: „Písek (3)“ je Písek. */
    static String nazev(String tema) {
        Matcher m = S_UROVNI.matcher(tema.trim());
        return m.matches() ? m.group(1) : tema.trim();
    }

    /** Jak široce hledat, viz {@link #PRESNE} až {@link #VOLNE}. Jiná číslice v závorce vrátí nulu. */
    static int uroven(String tema) {
        Matcher m = S_UROVNI.matcher(tema.trim());
        if (!m.matches()) return TITULEK;
        int u = Integer.parseInt(m.group(2));
        return u <= VOLNE ? u : 0;
    }

    /** Dotaz pro Google. Slova v uvozovkách hledá i skloňovaná, ale nenahrazuje je podobnými. */
    static String dotaz(String tema) {
        List<String> slova = slova(nazev(tema));
        int uroven = uroven(tema);
        if (uroven == VOLNE || slova.isEmpty() || maOperatory(nazev(tema))) return nazev(tema);
        return "\"" + String.join(uroven == PRESNE ? " " : "\" \"", slova) + "\"";
    }

    /** Uživatel si dotaz řídí sám operátory Googlu: uvozovky, OR, dvojtečka, minus. */
    private static boolean maOperatory(String nazev) {
        return nazev.matches(".*(\"|:| OR | -).*");
    }

    /** Články z Googlu, které odpovídají úrovni tématu. U širších úrovní a tématu s operátory platí, co Google najde. */
    static List<Zpravy.Clanek> zGooglu(List<Zpravy.Clanek> clanky, String tema) {
        List<String> slova = slova(nazev(tema));
        if (slova.isEmpty() || maOperatory(nazev(tema)) || uroven(tema) >= CLANEK) return clanky;
        return vTitulku(clanky, slova, uroven(tema));
    }

    /** Články z RSS vydavatelů, které mají v titulku nebo popisu všechna slova tématu a odpovídají jeho úrovni. */
    static List<Zpravy.Clanek> zRss(List<Zpravy.Clanek> clanky, String tema) {
        List<String> slova = slova(nazev(tema));
        if (slova.isEmpty()) return new ArrayList<>();
        List<Zpravy.Clanek> l = clanky;
        for (String s : slova) l = sJednim(l, new Slovo(s, false), c -> c.titulek + " " + c.nahled.perex);
        return uroven(tema) >= CLANEK ? l : vTitulku(l, slova, uroven(tema));
    }

    /**
     * Články s celým tématem v titulku, nebo aspoň s jeho posledním slovem: u jmen je to příjmení, jinak podstatné jméno.
     * Že jsou v článku i ostatní slova, je ověřené předem.
     */
    private static List<Zpravy.Clanek> vTitulku(List<Zpravy.Clanek> clanky, List<String> slova, int uroven) {
        if (uroven != PRESNE) return sJednim(clanky, new Slovo(slova.get(slova.size() - 1), false), c -> c.titulek);
        List<Zpravy.Clanek> l = clanky;
        for (String s : slova) l = sJednim(l, new Slovo(s, true), c -> c.titulek);
        String cele = " " + Zpravy.zjednodus(String.join(" ", slova)) + " ";
        return l.stream().filter(c -> (" " + Zpravy.zjednodus(c.titulek) + " ").contains(cele)).toList();
    }

    private static List<Zpravy.Clanek> sJednim(List<Zpravy.Clanek> clanky, Slovo slovo, Function<Zpravy.Clanek, String> text) {
        // Když se slovo uvnitř vět píše většinou s velkým písmenem, je to jméno a malé znamená něco jiného: Písek a písek.
        // Podle tématu samotného to poznat nejde, první písmeno v nastavení zvětší klávesnice.
        int velkych = 0, malych = 0;
        for (Zpravy.Clanek c : clanky) {
            List<String> l = slova(text.apply(c));
            for (int i = 1; i < l.size(); i++) {
                String s = Zpravy.zjednodus(l.get(i));
                if (!slovo.jmeno.matcher(s).matches() || slovo.pridavne.matcher(s).matches()) continue;
                if (Character.isUpperCase(l.get(i).charAt(0))) velkych++;
                else malych++;
            }
        }
        List<Zpravy.Clanek> vysledek = new ArrayList<>();
        for (Zpravy.Clanek c : clanky) {
            for (String t : slova(text.apply(c))) {
                String s = Zpravy.zjednodus(t);
                boolean sedi = slovo.pridavne.matcher(s).matches() // písecký se píše malým vždycky
                    || slovo.jmeno.matcher(s).matches() && (velkych <= malych || Character.isUpperCase(t.charAt(0)));
                if (!sedi) continue;
                vysledek.add(c);
                break;
            }
        }
        return vysledek;
    }

    private static List<String> slova(String text) {
        List<String> l = new ArrayList<>();
        for (String s : text.split("[^\\p{L}\\p{M}\\p{N}]+")) if (!Zpravy.zjednodus(s).isEmpty()) l.add(s);
        return l;
    }
}
