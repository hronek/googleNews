package cz.googlenewsplus;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;

/** Nastavení: rubriky, témata, weby, skryté zdroje a slova, obnova, záloha. Skryté zdroje platí hned, ostatní po uložení. */
public final class NastaveniActivity extends Activity {
    /** Ve stejném pořadí jako {@link Uloziste#INTERVALY}. */
    private static final String[] POPISY_INTERVALU =
        {"Každých 15 minut", "Každých 30 minut", "Každou hodinu", "Každé 2 hodiny", "Každé 4 hodiny"};

    private static final int ZALOHOVAT = 1, NACIST = 2;

    private final Map<String, CheckBox> rubriky = new LinkedHashMap<>();
    private Uloziste u;
    private EditText temata, weby, slova;
    private CheckBox mobilniData;
    private Spinner interval;
    /** Vrátil se skrytý zdroj, jeho zprávy je potřeba znovu stáhnout. */
    private boolean obnovit;

    @Override
    protected void onCreate(Bundle stav) {
        super.onCreate(stav);
        setContentView(R.layout.nastaveni);
        findViewById(R.id.koren).setOnApplyWindowInsetsListener((v, i) -> {
            Insets o = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(o.left, o.top, o.right, o.bottom);
            return WindowInsets.CONSUMED;
        });
        u = new Uloziste(this);
        LinearLayout seznam = findViewById(R.id.rubriky);
        for (String[] r : Zpravy.RUBRIKY) {
            CheckBox c = new CheckBox(this);
            c.setText(r[1]);
            c.setTextSize(16);
            c.setMinHeight(getResources().getDimensionPixelSize(R.dimen.radek));
            c.setSaveEnabled(false);
            seznam.addView(c);
            rubriky.put(r[0], c);
        }
        temata = findViewById(R.id.temata);
        slova = findViewById(R.id.slova);
        weby = findViewById(R.id.weby);
        mobilniData = findViewById(R.id.mobilniData);
        interval = findViewById(R.id.interval);
        interval.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, POPISY_INTERVALU));
        napln();
        findViewById(R.id.skryt).setOnClickListener(v -> {
            EditText novy = findViewById(R.id.novyZdroj);
            if (novy.getText().toString().isBlank()) return;
            u.skryjZdroj(novy.getText().toString());
            novy.setText("");
            ukazSkryte();
            ZpravyWidget.prekresli(this);
        });
        findViewById(R.id.ulozit).setOnClickListener(v -> {
            if (!uloz()) return;
            Toast.makeText(this, "Uloženo, zprávy se obnovují", Toast.LENGTH_SHORT).show();
            finish();
        });
        findViewById(R.id.zalohovat).setOnClickListener(v -> {
            if (uloz()) vyberSoubor(new Intent(Intent.ACTION_CREATE_DOCUMENT).putExtra(Intent.EXTRA_TITLE, "zpravy-plus.json"), ZALOHOVAT);
        });
        findViewById(R.id.nacist).setOnClickListener(v -> vyberSoubor(new Intent(Intent.ACTION_OPEN_DOCUMENT), NACIST));
    }

    /** Vyplní formulář uloženým nastavením. */
    private void napln() {
        for (Map.Entry<String, CheckBox> e : rubriky.entrySet()) e.getValue().setChecked(u.rubriky().contains(e.getKey()));
        temata.setText(u.temata());
        weby.setText(u.weby());
        slova.setText(u.slova());
        mobilniData.setChecked(u.iMobilniData());
        for (int i = 0; i < Uloziste.INTERVALY.length; i++) if (Uloziste.INTERVALY[i] == u.intervalMinut()) interval.setSelection(i);
    }

    private void vyberSoubor(Intent i, int pozadavek) {
        try {
            startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"), pozadavek);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "V telefonu není aplikace na výběr souborů", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int pozadavek, int vysledek, Intent data) {
        if (vysledek != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (pozadavek == ZALOHOVAT) {
                try (OutputStream ven = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    ven.write(u.zaloha().getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, "Nastavení je uložené v souboru", Toast.LENGTH_SHORT).show();
            } else {
                try (InputStream dovnitr = getContentResolver().openInputStream(data.getData())) {
                    u.nactiZalohu(new String(dovnitr.readNBytes(5_000_000), StandardCharsets.UTF_8));
                }
                napln();
                ukazSkryte();
                ObnovaJob.naplanuj(this);
                ZpravyWidget.obnov(this);
                Toast.makeText(this, "Nastavení je načtené, zprávy se obnovují", Toast.LENGTH_SHORT).show();
            }
        } catch (IOException | RuntimeException e) {
            Log.w("ZpravyPlus", "Záloha nastavení", e);
            Toast.makeText(this, pozadavek == ZALOHOVAT ? "Soubor nejde uložit" : "Tohle není záloha nastavení Zpráv+", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ((TextView) findViewById(R.id.spotreba)).setText(u.spotreba());
        ukazSkryte();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (obnovit) ZpravyWidget.obnov(this);
        obnovit = false;
    }

    private void ukazSkryte() {
        LinearLayout seznam = findViewById(R.id.skryteZdroje);
        seznam.removeAllViews();
        for (String z : u.skryteZdroje()) {
            View radek = getLayoutInflater().inflate(R.layout.radek_zdroje, seznam, false);
            ((TextView) radek.findViewById(R.id.nazevZdroje)).setText(z);
            radek.findViewById(R.id.vratit).setContentDescription("Vrátit " + z);
            radek.findViewById(R.id.vratit).setOnClickListener(v -> {
                u.vratZdroj(z);
                obnovit = true;
                ukazSkryte();
            });
            seznam.addView(radek);
        }
    }

    /** Uloží formulář a spustí obnovu. False, když je v něm něco špatně. */
    private boolean uloz() {
        Set<String> vybrane = new HashSet<>();
        for (Map.Entry<String, CheckBox> e : rubriky.entrySet()) if (e.getValue().isChecked()) vybrane.add(e.getKey());
        List<String> adresy = new ArrayList<>();
        for (String r : Uloziste.radky(weby.getText().toString())) {
            if (Weby.adresa(r) == null) {
                Toast.makeText(this, "Tohle není adresa: " + r, Toast.LENGTH_LONG).show();
                return false;
            }
            adresy.add(Weby.adresa(r));
        }
        if (vybrane.isEmpty() && adresy.isEmpty() && temata.getText().toString().isBlank()) {
            Toast.makeText(this, "Vyber aspoň jednu rubriku, nebo zadej téma či web", Toast.LENGTH_LONG).show();
            return false;
        }
        try {
            u.ulozNastaveni(u.nastaveni().put("rubriky", new JSONArray(vybrane)).put("temata", temata.getText().toString())
                .put("weby", String.join("\n", adresy)).put("slova", slova.getText().toString()).put("mobilniData", mobilniData.isChecked())
                .put("intervalMinut", Uloziste.INTERVALY[interval.getSelectedItemPosition()]));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        ObnovaJob.naplanuj(this);
        ZpravyWidget.obnov(this);
        obnovit = false;
        return true;
    }
}
