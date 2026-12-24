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
import android.graphics.Typeface;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.SpannableString;
import android.text.style.LeadingMarginSpan;
import android.text.style.StyleSpan;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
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
    private static final int ZALOZEK = 9;
    /** Právě zobrazená obrazovka, aby se překreslila spolu s widgetem. */
    private static volatile CelaObrazovkaActivity zobrazena;

    private final LruCache<String, Bitmap> obrazky = new LruCache<>(12);
    private final ExecutorService nacitani = Executors.newFixedThreadPool(2);
    private final Karty karty = new Karty();
    private ListView seznam;
    /** Pás se záložkami: posuvná část a v ní záložky, na krajích šipky, když pás pokračuje. */
    private View pas;
    private HorizontalScrollView posuv;
    private LinearLayout zalozky;
    /** Výběr kategorie nebo webu v záložce Moje weby a kódy jeho položek. */
    private Spinner weby;
    private List<String> kodyWebu = new ArrayList<>();
    /** Kód otevřené záložky, viz {@link Uloziste#zalozka}. */
    private String zalozka = VSE;
    private ImageView cteni;
    /** Zprávy, které při listování odjely nahoru z displeje a ještě nejsou uložené. */
    private final List<Uloziste.Karta> prolistovane = new ArrayList<>();
    /** Widget ještě neukazuje, co se tu prolistovalo. */
    private boolean prekreslitWidget;
    private boolean iProlistovane;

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
        // jsou až pod zprávami, aby na ně dosáhl palec, výběr webu je hned nad nimi
        weby = (Spinner) getLayoutInflater().inflate(R.layout.weby, (ViewGroup) koren, false);
        ((ViewGroup) koren).addView(weby);
        pas = getLayoutInflater().inflate(R.layout.zalozky, (ViewGroup) koren, false);
        ((ViewGroup) koren).addView(pas);
        zalozky = pas.findViewById(R.id.zalozky);
        posuv = pas.findViewById(R.id.posuv);
        posuv.setOnScrollChangeListener((v, x, y, stareX, stareY) -> ukazSipky());
        zalozky.addOnLayoutChangeListener((v, a, b, c, d, e, f, g, h) -> v.post(this::ukazSipky));
        pas.findViewById(R.id.sipkaVlevo).setOnClickListener(v -> posuv.smoothScrollBy(-posuv.getWidth(), 0));
        pas.findViewById(R.id.sipkaVpravo).setOnClickListener(v -> posuv.smoothScrollBy(posuv.getWidth(), 0));
        weby.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> l, View v, int i, long id) {
                // hlásí se i nastavení z kódu, a to až po překreslení, kdy už může být otevřená jiná záložka
                if (Weby.jeWeb(zalozka) && !kodyWebu.get(i).equals(zalozka)) otevriZalozku(kodyWebu.get(i));
            }

            @Override
            public void onNothingSelected(AdapterView<?> l) {
            }
        });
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
        seznam.setOnScrollListener(new Listovani());
        seznam.setOnItemClickListener((l, v, i, id) -> OtevriActivity.otevri(this, karty.getItem(i).id, karty.getItem(i).odkaz));
        koren.setOnApplyWindowInsetsListener((v, i) -> {
            Insets o = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(o.left, o.top, o.right, o.bottom);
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
        ulozProlistovane();
        if (prekreslitWidget) ZpravyWidget.prekresli(this);
        prekreslitWidget = false;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        nacitani.shutdownNow();
        super.onDestroy();
    }

    private void ukaz(String stav) {
        if (isDestroyed()) return;
        ulozProlistovane(); // než se karty znovu načtou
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
        iProlistovane = u.iProlistovane();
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

    /** Záložky podle nastavení. Když je z čeho vybírat jen Vše a jedna rubrika nebo web, neukazují se. */
    private void ukazZalozky(Uloziste u) {
        Map<String, String> nazvy = new LinkedHashMap<>();
        ukazWeby(u);
        nazvy.put(VSE, "Vše");
        for (String[] r : Zpravy.RUBRIKY) if (u.rubriky().contains(r[0])) nazvy.put(r[0], r[2]);
        for (String t : Uloziste.radky(u.temata())) nazvy.put(Zpravy.TEMA + t, Tema.nazev(t));
        if (!kodyWebu.isEmpty()) nazvy.put(Weby.KOD, "Weby");
        if (!u.ulozene().isEmpty() || zalozka.equals(ULOZENE)) nazvy.put(ULOZENE, "Uložené");
        if (!nazvy.containsKey(zalozka) && !kodyWebu.contains(zalozka)) zalozka = VSE; // rubrika se mezitím v nastavení vypnula
        weby.setVisibility(Weby.jeWeb(zalozka) && kodyWebu.size() > 2 ? View.VISIBLE : View.GONE);
        pas.setVisibility(nazvy.size() > 2 || kodyWebu.size() > 2 ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.prazdno)).setText(zalozka.equals(VSE) ? R.string.prazdno
            : zalozka.equals(ULOZENE) ? R.string.prazdne_ulozene : R.string.prazdna_zalozka);
        if (!new ArrayList<>(nazvy.keySet()).equals(zalozky.getTag())) {
            zalozky.setTag(new ArrayList<>(nazvy.keySet()));
            zalozky.removeAllViews();
            for (Map.Entry<String, String> n : nazvy.entrySet()) {
                TextView t = (TextView) getLayoutInflater().inflate(R.layout.zalozka, zalozky, false);
                t.setText(n.getValue());
                t.setCompoundDrawablesRelativeWithIntrinsicBounds(0, ikona(n.getKey()), 0, 0);
                String nazev = Zpravy.nazevZalozky(n.getKey());
                t.setTooltipText(nazev.equals(n.getKey()) ? n.getValue() : nazev); // podržením celý název
                t.setContentDescription(t.getTooltipText());
                t.setTag(n.getKey());
                t.setMinWidth(sirkaZalozky(nazvy.size()));
                t.setMaxWidth(sirkaZalozky(nazvy.size())); // když se vejdou všechny, rozdělí si celou šířku
                t.setOnClickListener(v -> otevriZalozku(n.getKey()));
                zalozky.addView(t);
            }
            zalozky.post(this::posunNaVybranou);
        }
        for (int i = 0; i < zalozky.getChildCount(); i++) {
            View t = zalozky.getChildAt(i);
            t.setSelected(vPasu().equals(t.getTag()));
        }
    }

    /** Na šířku telefonu se vejde {@link #ZALOZEK} záložek. Když je jich víc, tak o jednu míň a šipka. */
    private int sirkaZalozky(int pocet) {
        int sirka = getResources().getDisplayMetrics().widthPixels - posuv.getPaddingLeft() - posuv.getPaddingRight();
        int dil = pocet <= ZALOZEK ? sirka / ZALOZEK : (sirka - getResources().getDimensionPixelSize(R.dimen.sipka)) / (ZALOZEK - 1);
        return Math.min(dil, getResources().getDimensionPixelSize(R.dimen.radek)); // na šířku a na tabletu
    }

    private void ukazSipky() {
        pas.findViewById(R.id.sipkaVlevo).setVisibility(posuv.canScrollHorizontally(-1) ? View.VISIBLE : View.GONE);
        pas.findViewById(R.id.sipkaVpravo).setVisibility(posuv.canScrollHorizontally(1) ? View.VISIBLE : View.GONE);
    }

    private static int ikona(String zalozka) {
        return switch (zalozka) {
            case VSE -> R.drawable.ic_zalozka_vse;
            case ULOZENE -> R.drawable.ic_zalozka_ulozene;
            case Weby.KOD -> R.drawable.ic_zalozka_weby;
            case "HLAVNI" -> R.drawable.ic_zalozka_hlavni;
            case "NATION" -> R.drawable.ic_zalozka_cesko;
            case "WORLD" -> R.drawable.ic_zalozka_svet;
            case "BUSINESS" -> R.drawable.ic_zalozka_byznys;
            case "TECHNOLOGY" -> R.drawable.ic_zalozka_tech;
            case "SPORTS" -> R.drawable.ic_zalozka_sport;
            case "SCIENCE" -> R.drawable.ic_zalozka_veda;
            case "ENTERTAINMENT" -> R.drawable.ic_zalozka_kultura;
            default -> R.drawable.ic_zalozka_tema;
        };
    }

    /** Nabídka pro záložku Moje weby: všechny dohromady, každá kategorie a každý web zvlášť. Bez webů je prázdná. */
    private void ukazWeby(Uloziste u) {
        Map<String, String> nazvy = new LinkedHashMap<>(), nabidka = u.nabidkaWebu();
        if (!nabidka.isEmpty()) nazvy.put(Weby.KOD, "Všechny weby");
        nazvy.putAll(nabidka);
        kodyWebu = new ArrayList<>(nazvy.keySet());
        if (!new ArrayList<>(nazvy.entrySet()).equals(weby.getTag())) {
            weby.setTag(new ArrayList<>(nazvy.entrySet()));
            weby.setAdapter(new NabidkaWebu(kodyWebu, new ArrayList<>(nazvy.values())));
        }
        if (kodyWebu.contains(zalozka)) weby.setSelection(kodyWebu.indexOf(zalozka));
    }

    /** Kód otevřené záložky v pásu dole, kategorie a jednotlivé weby tam vlastní nemají. */
    private String vPasu() {
        return Weby.jeWeb(zalozka) ? Weby.KOD : zalozka;
    }

    private void otevriZalozku(String kod) {
        ulozProlistovane(); // stejná zpráva může být i v nové záložce
        zalozka = kod;
        Uloziste u = new Uloziste(this);
        ukazZalozky(u);
        karty.nastav(u.zalozka(zalozka));
        seznam.setSelection(0);
        posunNaVybranou();
    }

    /** Vybraná záložka má být vidět i s kouskem sousedních. */
    private void posunNaVybranou() {
        View v = zalozky.findViewWithTag(vPasu());
        if (v != null) v.requestRectangleOnScreen(new Rect(-v.getWidth() / 2, 0, v.getWidth() * 3 / 2, 1));
    }

    private void ulozProlistovane() {
        if (prolistovane.isEmpty()) return;
        new Uloziste(this).oznacProlistovane(prolistovane);
        prolistovane.clear();
        prekreslitWidget = true;
    }

    /** Zapisuje zprávy, které při listování prstem odjedou nahoru z displeje, a na konci seznamu i ty poslední. */
    private final class Listovani implements AbsListView.OnScrollListener {
        private boolean prstem;
        /** Co bylo nahoře při minulém posunu. Po obnově nebo změně záložky se počítá znovu, nové zprávy nahoře nikdo neviděl. */
        private List<Uloziste.Karta> minule;
        private int prvniMinule;

        @Override
        public void onScrollStateChanged(AbsListView l, int stav) {
            prstem = stav != SCROLL_STATE_IDLE;
            if (!prstem) ulozProlistovane();
        }

        @Override
        public void onScroll(AbsListView l, int prvni, int videt, int celkem) {
            if (prstem && minule == karty.karty && !zalozka.equals(ULOZENE)) {
                boolean konec = videt > 0 && prvni + videt == celkem
                    && l.getChildAt(videt - 1).getBottom() <= l.getHeight() - l.getPaddingBottom();
                for (int i = prvniMinule; i < (konec ? celkem : prvni); i++) {
                    Uloziste.Karta k = karty.getItem(i);
                    if (k.prolistovana || !iProlistovane) continue;
                    k.prolistovana = true; // zešedne, až se k ní uživatel vrátí
                    prolistovane.add(k);
                }
            }
            minule = karty.karty;
            prvniMinule = prvni;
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

    /** Položky výběru webu. V rozbalené nabídce jsou kategorie tučně a jejich weby odsazené pod nimi. */
    private final class NabidkaWebu extends ArrayAdapter<String> {
        private final List<String> kody;

        NabidkaWebu(List<String> kody, List<String> nazvy) {
            super(CelaObrazovkaActivity.this, android.R.layout.simple_spinner_dropdown_item, nazvy);
            this.kody = kody;
        }

        @Override
        public View getDropDownView(int i, View v, ViewGroup rodic) {
            TextView t = (TextView) super.getDropDownView(i, v, rodic);
            SpannableString s = new SpannableString(getItem(i));
            Object styl = null;
            if (kody.get(i).startsWith(Weby.KATEGORIE)) styl = new StyleSpan(Typeface.BOLD);
            else if (kody.subList(0, i).stream().anyMatch(k -> k.startsWith(Weby.KATEGORIE))) {
                styl = new LeadingMarginSpan.Standard(getResources().getDimensionPixelSize(R.dimen.odsazeni));
            }
            if (styl != null) s.setSpan(styl, 0, s.length(), 0);
            t.setText(s);
            return t;
        }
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
            perex.setTextColor(getColor(k.seda() ? R.color.text_precteny : R.color.text_vedlejsi));
            TextView titulek = v.findViewById(R.id.titulek);
            titulek.setText(k.titulek);
            titulek.setTextColor(getColor(k.seda() ? R.color.text_precteny : R.color.text));
            obrazek.setImageAlpha(k.seda() ? ZpravyWidget.PRECTENA_ALFA : 255);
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
