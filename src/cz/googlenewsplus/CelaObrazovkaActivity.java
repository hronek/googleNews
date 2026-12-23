package cz.googlenewsplus;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.os.Bundle;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Stejné zprávy jako ve widgetu, ale přes celý displej. Otevírá se ikonou aplikace a tlačítkem ve widgetu. */
public final class CelaObrazovkaActivity extends Activity {
    /** Právě zobrazená obrazovka, aby se překreslila spolu s widgetem. */
    private static volatile CelaObrazovkaActivity zobrazena;

    private final LruCache<String, Bitmap> obrazky = new LruCache<>(12);
    private final ExecutorService nacitani = Executors.newFixedThreadPool(2);
    private final Karty karty = new Karty();
    private ListView seznam;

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
        karty.nastav(new Uloziste(this).karty());
        if (ctena == null) {
            if (prvni != null) seznam.setSelection(0);
            return;
        }
        for (int i = 0; i < karty.getCount(); i++) {
            if (karty.getItem(i).id.equals(ctena)) seznam.setSelectionFromTop(i, posun);
        }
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
