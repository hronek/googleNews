package cz.googlenewsplus;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Stejné zprávy jako ve widgetu, ale přes celý displej. Otevírá se ikonou aplikace a tlačítkem ve widgetu. */
public final class CelaObrazovkaActivity extends Activity {
    private static final String VSE = "VSE", ULOZENE = "ULOZENE";
    /** Právě zobrazená obrazovka, aby se překreslila spolu s widgetem. */
    private static volatile CelaObrazovkaActivity zobrazena;

    private final LruCache<String, Bitmap> obrazky = new LruCache<>(12);
    private final ExecutorService nacitani = Executors.newFixedThreadPool(2);
    private final Karty karty = new Karty();
    private ListView seznam;
    private LinearLayout zalozky;
    /** Kód otevřené záložky: {@link #VSE}, {@link #ULOZENE}, rubrika, téma nebo {@link Weby#KOD}. */
    private String zalozka = VSE;

    static void prekresli(String stav) {
        CelaObrazovkaActivity a = zobrazena;
        if (a != null) a.runOnUiThread(() -> a.ukaz(stav));
    }

    @Override
    protected void onCreate(Bundle ulozeno) {
        super.onCreate(ulozeno);
        setContentView(R.layout.widget);
        View koren = findViewById(android.R.id.background);
        koren.setBackgroundColor(getColor(R.color.pozadi));
        koren.setClipToOutline(false);
        findViewById(R.id.cela).setVisibility(View.GONE);
        // jen tady: widget vodorovné posouvání neumí, proto záložky nejsou ve společném rozvržení
        View pas = getLayoutInflater().inflate(R.layout.zalozky, (ViewGroup) koren, false);
        ((ViewGroup) koren).addView(pas, 1);
        zalozky = pas.findViewById(R.id.zalozky);
        if (ulozeno != null) zalozka = ulozeno.getString("zalozka", VSE);
        findViewById(R.id.nastaveni).setOnClickListener(v -> startActivity(new Intent(this, NastaveniActivity.class)));
        findViewById(R.id.obnovit).setOnClickListener(v -> {
            ZpravyWidget.obnov(this);
            seznam.setSelection(0); // až po překreslení, to drží rozečtené místo
        });
        seznam = findViewById(R.id.seznam);
        seznam.setEmptyView(findViewById(R.id.prazdno));
        seznam.setAdapter(karty);
        seznam.setOnItemClickListener((l, v, i, id) -> OtevriActivity.otevri(this, karty.getItem(i).id, karty.getItem(i).odkaz));
        int okraj = seznam.getPaddingBottom();
        koren.setOnApplyWindowInsetsListener((v, i) -> {
            Insets o = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(o.left, o.top, o.right, 0);
            // karty projíždějí až k dolnímu okraji displeje, jen poslední se zastaví nad systémovou lištou
            seznam.setPaddingRelative(seznam.getPaddingStart(), 0, seznam.getPaddingEnd(), okraj + o.bottom);
            return WindowInsets.CONSUMED;
        });
        ObnovaJob.naplanuj(this); // obnovovat i bez widgetu na ploše
    }

    @Override
    protected void onSaveInstanceState(Bundle kam) {
        super.onSaveInstanceState(kam);
        kam.putString("zalozka", zalozka);
    }

    @Override
    protected void onStart() {
        super.onStart();
        zobrazena = this;
        ukaz(ZpravyWidget.stav(this));
        ObnovaJob.kdyzJsouStare(this);
    }

    @Override
    protected void onStop() {
        if (zobrazena == this) zobrazena = null;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        nacitani.shutdownNow();
        super.onDestroy();
    }

    private void ukaz(String stav) {
        if (isDestroyed()) return;
        ((TextView) findViewById(R.id.stav)).setText(stav);
        // nahoře se ukážou nové zprávy, jinak zůstane na místě karta, kterou má uživatel před sebou
        String ctena = null;
        int posun = 0;
        View prvni = seznam.getChildAt(0);
        if (prvni != null && (seznam.getFirstVisiblePosition() > 0 || prvni.getTop() < 0)) {
            ctena = karty.getItem(seznam.getFirstVisiblePosition()).id;
            posun = prvni.getTop();
        }
        Uloziste u = new Uloziste(this);
        ukazZalozky(u);
        karty.nastav(kartyZalozky(u));
        if (ctena == null) {
            if (prvni != null) seznam.setSelection(0);
            return;
        }
        for (int i = 0; i < karty.getCount(); i++) {
            if (karty.getItem(i).id.equals(ctena)) seznam.setSelectionFromTop(i, posun);
        }
    }

    private List<Uloziste.Karta> kartyZalozky(Uloziste u) {
        if (zalozka.equals(VSE)) return u.vyber();
        if (zalozka.equals(ULOZENE)) return u.ulozene();
        List<Uloziste.Karta> l = u.karty();
        l.removeIf(k -> !k.zalozky.contains(zalozka));
        return l;
    }

    /** Záložky podle nastavení. Když je z čeho vybírat jen Vše a jedna rubrika, neukazují se. */
    private void ukazZalozky(Uloziste u) {
        Map<String, String> nazvy = new LinkedHashMap<>();
        nazvy.put(VSE, "Vše");
        for (String[] r : Zpravy.RUBRIKY) if (u.rubriky().contains(r[0])) nazvy.put(r[0], r[1]);
        for (String t : Uloziste.radky(u.temata())) nazvy.put(Zpravy.TEMA + t, t);
        if (!u.weby().isBlank()) nazvy.put(Weby.KOD, "Moje weby");
        if (!u.ulozene().isEmpty() || zalozka.equals(ULOZENE)) nazvy.put(ULOZENE, "Uložené");
        if (!nazvy.containsKey(zalozka)) zalozka = VSE; // rubrika se mezitím v nastavení vypnula
        ((View) zalozky.getParent()).setVisibility(nazvy.size() > 2 ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.prazdno)).setText(zalozka.equals(VSE) ? R.string.prazdno
            : zalozka.equals(ULOZENE) ? R.string.prazdne_ulozene : R.string.prazdna_zalozka);
        if (!new ArrayList<>(nazvy.keySet()).equals(zalozky.getTag())) {
            zalozky.setTag(new ArrayList<>(nazvy.keySet()));
            zalozky.removeAllViews();
            for (Map.Entry<String, String> n : nazvy.entrySet()) {
                TextView t = (TextView) getLayoutInflater().inflate(R.layout.zalozka, zalozky, false);
                t.setText(n.getValue());
                t.setTag(n.getKey());
                t.setOnClickListener(v -> otevriZalozku(n.getKey()));
                zalozky.addView(t);
            }
            zalozky.post(this::posunNaVybranou);
        }
        for (int i = 0; i < zalozky.getChildCount(); i++) {
            View t = zalozky.getChildAt(i);
            t.setSelected(zalozka.equals(t.getTag()));
        }
    }

    private void otevriZalozku(String kod) {
        zalozka = kod;
        Uloziste u = new Uloziste(this);
        ukazZalozky(u);
        karty.nastav(kartyZalozky(u));
        seznam.setSelection(0);
        posunNaVybranou();
    }

    /** Vybraná záložka má být vidět i s kouskem sousedních. */
    private void posunNaVybranou() {
        View v = zalozky.findViewWithTag(zalozka);
        if (v != null) v.requestRectangleOnScreen(new Rect(-v.getWidth() / 2, 0, v.getWidth() * 3 / 2, 1));
    }

    private void nactiObrazek(ImageView kam, String jmeno) {
        kam.setTag(jmeno);
        Bitmap hotovy = obrazky.get(jmeno);
        kam.setImageBitmap(hotovy);
        if (hotovy != null || jmeno.isEmpty()) return;
        nacitani.execute(() -> {
            if (!jmeno.equals(kam.getTag())) return; // karta už mezitím patří jiné zprávě
            Bitmap b = BitmapFactory.decodeFile(new File(Uloziste.slozkaObrazku(this), jmeno).getPath());
            if (b == null) return;
            obrazky.put(jmeno, b);
            runOnUiThread(() -> {
                if (jmeno.equals(kam.getTag())) kam.setImageBitmap(b);
            });
        });
    }

    private final class Karty extends BaseAdapter {
        private List<Uloziste.Karta> karty = new ArrayList<>();

        void nastav(List<Uloziste.Karta> nove) {
            karty = nove;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return karty.size();
        }

        @Override
        public Uloziste.Karta getItem(int i) {
            return karty.get(i);
        }

        @Override
        public long getItemId(int i) {
            return karty.get(i).id.hashCode();
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(int i, View v, ViewGroup rodic) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.karta, rodic, false);
            Uloziste.Karta k = getItem(i);
            ImageView obrazek = v.findViewById(R.id.obrazek);
            obrazek.setVisibility(k.obrazek.isEmpty() ? View.GONE : View.VISIBLE);
            // výška je daná předem, aby seznam po načtení obrázku neposkočil
            int sirka = rodic.getWidth() - rodic.getPaddingLeft() - rodic.getPaddingRight();
            obrazek.getLayoutParams().height = sirka * Uloziste.VYSKA / Uloziste.SIRKA;
            nactiObrazek(obrazek, k.obrazek);
            TextView perex = v.findViewById(R.id.perex);
            perex.setVisibility(k.perex.isEmpty() ? View.GONE : View.VISIBLE);
            perex.setText(k.perex);
            perex.setTextColor(getColor(k.prectena ? R.color.text_precteny : R.color.text_vedlejsi));
            TextView titulek = v.findViewById(R.id.titulek);
            titulek.setText(k.titulek);
            titulek.setTextColor(getColor(k.prectena ? R.color.text_precteny : R.color.text));
            obrazek.setImageAlpha(k.prectena ? ZpravyWidget.PRECTENA_ALFA : 255);
            ((TextView) v.findViewById(R.id.zdroj)).setText(ZpravyWidget.zdroj(k));
            TextView jinde = v.findViewById(R.id.jinde);
            jinde.setVisibility(k.jinde.isEmpty() ? View.GONE : View.VISIBLE);
            jinde.setText(ZpravyWidget.jinde(k));
            jinde.setOnClickListener(x -> startActivity(NabidkaActivity.zamer(CelaObrazovkaActivity.this, NabidkaActivity.JINDE, k.id)));
            v.findViewById(R.id.vic).setOnClickListener(
                x -> startActivity(NabidkaActivity.zamer(CelaObrazovkaActivity.this, NabidkaActivity.MOZNOSTI, k.id)));
            return v;
        }
    }
}
