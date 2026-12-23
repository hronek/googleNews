package cz.googlenewsplus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Co uživatele zajímá, podle zdrojů a slov v titulcích článků, které otevřel. Počítá se jen v telefonu.
 * Zprávy se podle toho mírně posouvají, nikdy neskrývají. Bez tříd Androidu, aby šlo testovat na PC.
 */
final class Zajem {
    /** Po kolika otevřených článcích začne řazení působit. */
    static final int ZACATEK = 20;
    /** O kolik míst nejvýš se zpráva posune. */
    static final int POSUN = 10;
    private static final double SLABNE_ZA_DEN = 0.97;
    private static final long DEN = 24 * 3600_000L;
    /** Kolik pomyslných článků drží výsledek u průměru, dokud je dat málo. */
    private static final double OPATRNOST = 20;
    /** Běžná slova, která o zájmu nic neříkají (první čtyři nebo pět písmen). */
    private static final Set<String> BEZNA = Set.of("podle", "proti", "kvuli", "ktery", "ktera", "ktere", "kteri", "bude", "budou",
        "byla", "bylo", "byli", "pres", "pouze", "stale", "kolem", "behem", "jsou", "jako", "jeho", "jejic", "jeji", "nebo", "pred", "mezi", "bez", "take", "jeste", "proc", "kdyz",
        "podiv", "video", "foto", "onlin", "ceske", "cesky", "ceska", "cesko", "novy", "nova", "nove", "rekl", "rekla", "lide", "lidi", "rok", "roku");

    int otevreno;
    /** Součet vah všech otevřených článků, starší postupně slábnou. */
    double celkem;
    long slablo;
    final Map<String, Double> zdroje = new HashMap<>(), slova = new HashMap<>();

    void otevrel(String titulek, String zdroj, long ted) {
        if (slablo == 0) slablo = ted;
        long dnu = (ted - slablo) / DEN;
        if (dnu > 0) {
            double k = Math.pow(SLABNE_ZA_DEN, dnu);
            celkem *= k;
            for (Map<String, Double> m : List.of(zdroje, slova)) {
                m.replaceAll((s, v) -> v * k);
                m.values().removeIf(v -> v < 0.3);
            }
            slablo += dnu * DEN;
        }
        otevreno++;
        celkem++;
        zdroje.merge(Zpravy.zjednodus(zdroj), 1.0, Double::sum);
        for (String s : zaklady(titulek)) slova.merge(s, 1.0, Double::sum);
    }

    /** Začátky slov z titulku, aby se „volby“ a „volbách“ počítaly jako totéž. */
    static Set<String> zaklady(String titulek) {
        Set<String> l = new LinkedHashSet<>();
        for (String s : Zpravy.zjednodus(titulek).split(" ")) {
            String z = s.length() > 5 ? s.substring(0, 5) : s;
            if (s.length() >= 4 && !s.matches("\\d+") && !BEZNA.contains(z)) l.add(z);
        }
        return l;
    }

    /** Posune zajímavější zprávy nejvýš o {@link #POSUN} míst nahoru, ostatní zůstanou v pořadí. */
    List<Zpravy.Clanek> serad(List<Zpravy.Clanek> clanky) {
        if (otevreno < ZACATEK || clanky.isEmpty()) return clanky;
        Map<String, Integer> zdrojeTed = new HashMap<>(), slovaTed = new HashMap<>();
        for (Zpravy.Clanek c : clanky) {
            zdrojeTed.merge(Zpravy.zjednodus(c.zdroj), 1, Integer::sum);
            for (String s : zaklady(c.titulek)) slovaTed.merge(s, 1, Integer::sum);
        }
        Map<Zpravy.Clanek, Double> misto = new HashMap<>();
        for (int i = 0; i < clanky.size(); i++) {
            Zpravy.Clanek c = clanky.get(i);
            String zdroj = Zpravy.zjednodus(c.zdroj);
            List<Double> body = new ArrayList<>();
            for (String s : zaklady(c.titulek)) {
                // jediné otevření ještě není zájem
                if (slova.getOrDefault(s, 0.0) > 1.5) body.add(nadPrumer(slova.get(s), slovaTed.get(s), clanky.size()));
            }
            body.sort(Collections.reverseOrder());
            double soucet = nadPrumer(zdroje.getOrDefault(zdroj, 0.0), zdrojeTed.get(zdroj), clanky.size());
            for (int j = 0; j < Math.min(2, body.size()); j++) soucet += body.get(j);
            long posun = Math.min(POSUN, Math.round(4 * soucet));
            misto.put(c, posun == 0 ? i : i - posun - 0.5); // půlka navíc: na cílovém místě předběhne tu, která tam je
        }
        List<Zpravy.Clanek> l = new ArrayList<>(clanky);
        l.sort(Comparator.comparing(misto::get));
        return l;
    }

    /** Kolikrát častěji se to objevuje v otevřených článcích než v dnešní nabídce, logaritmicky. Nula, když ne častěji. */
    private double nadPrumer(double vaha, int vNabidce, int nabidka) {
        double bezne = (double) vNabidce / nabidka;
        double uzivatel = (vaha + OPATRNOST * bezne) / (celkem + OPATRNOST);
        return Math.max(0, Math.log(uzivatel / bezne));
    }
}
