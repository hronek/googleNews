package cz.googlenewsplus;

import static android.Manifest.permission.POST_NOTIFICATIONS;
import static cz.googlenewsplus.Uloziste.ULOZENE;
import static cz.googlenewsplus.Uloziste.VSE;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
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
    private static final String ZALOZKA = "zalozka";
    /** Právě zobrazená obrazovka, aby se překreslila spolu s widgetem. */
    private static volatile CelaObrazovkaActivity zobrazena;

    private final LruCache<String, Bitmap> obrazky = new LruCache<>(12);
    private final ExecutorService nacitani = Executors.newFixedThreadPool(2);
    private final Karty karty = new Karty();
    private ListView seznam;
    private LinearLayout zalozky;
    /** Kód otevřené záložky, viz {@link Uloziste#zalozka}. */
    private String zalozka = VSE;
    private ImageView cteni;

    /** Otevře obrazovku rovnou na záložce. */
    static Intent zamer(Context ctx, String zalozka) {
        return new Intent(ctx, CelaObrazovkaActivity.class).putExtra(ZALOZKA, zalozka);
    }

    /** Čtení nahlas začalo nebo skončilo. */
    static void cteniZmeneno() {
        CelaObrazovkaActivity a = zobrazena;
        if (a != null) a.runOnUiThread(a::ukazCteni);
    }

    /** Nabídne stažení českého hlasu. */
    static void chybiHlas() {
        CelaObrazovkaActivity a = zobrazena;
        if (a == null) return;
        try {
            a.startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
        } catch (ActivityNotFoundException e) {
            // zůstane hláška, že hlas chybí
        }
    }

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
        cteni = findViewById(R.id.cela); // na celé obrazovce je místo zvětšení čtení nahlas
        cteni.setOnClickListener(v -> prepniCteni());
        // jen tady: widget vodorovné posouvání neumí, proto záložky nejsou ve společném rozvržení
        View pas = getLayoutInflater().inflate(R.layout.zalozky, (ViewGroup) koren, false);
        ((ViewGroup) koren).addView(pas, 1);
        zalozky = pas.findViewById(R.id.zalozky);
        if (ulozeno != null) zalozka = ulozeno.getString(ZALOZKA, VSE);
        else if (getIntent().hasExtra(ZALOZKA)) zalozka = getIntent().getStringExtra(ZALOZKA);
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
        kam.putString(ZALOZKA, zalozka);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra(ZALOZKA)) otevriZalozku(i.getStringExtra(ZALOZKA));
    }

    private void ukazCteni() {
        cteni.setImageResource(CteniService.bezi() ? R.drawable.ic_zastavit : R.drawable.ic_cist);
        cteni.setContentDescription(CteniService.bezi() ? "Zastavit čtení" : "Číst nahlas");
    }

    private void prepniCteni() {
        if (CteniService.bezi()) CteniService.zastav(this);
        else if (checkSelfPermission(POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) CteniService.spust(this, zalozka);
        else requestPermissions(new String[] {POST_NOTIFICATIONS}, 1); // kvůli tlačítkům Další a Zastavit v liště
    }

    @Override
    public void onRequestPermissionsResult(int pozadavek, String[] opravneni, int[] vysledky) {
        CteniService.spust(this, zalozka); // bez oznámení se čte taky, zastavit jde tady
    }

    @Override
    protected void onStart() {
        super.onStart();
        zobrazena = this;
        ukazCteni();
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
        karty.nastav(u.zalozka(zalozka));
        if (ctena == null) {
            if (prvni != null) seznam.setSelection(0);
            return;
        }
        for (int i = 0; i < karty.getCount(); i++) {
            if (karty.getItem(i).id.equals(ctena)) seznam.setSelectionFromTop(i, posun);
        }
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
        karty.nastav(u.zalozka(zalozka));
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
