package cz.googlenewsplus;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;

/** Nastavení: rubriky, vlastní témata, skryté zdroje a slova, obnova. Skryté zdroje platí hned, ostatní po uložení. */
public final class NastaveniActivity extends Activity {
    /** Ve stejném pořadí jako {@link Uloziste#INTERVALY}. */
    private static final String[] POPISY_INTERVALU =
        {"Každých 15 minut", "Každých 30 minut", "Každou hodinu", "Každé 2 hodiny", "Každé 4 hodiny"};

    private final Map<String, CheckBox> rubriky = new LinkedHashMap<>();
    private Uloziste u;
    private EditText temata, slova;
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
        Set<String> vybrane = u.rubriky();
        for (String[] r : Zpravy.RUBRIKY) {
            CheckBox c = new CheckBox(this);
            c.setText(r[1]);
            c.setTextSize(16);
            c.setMinHeight(getResources().getDimensionPixelSize(R.dimen.radek));
            c.setChecked(vybrane.contains(r[0]));
            c.setSaveEnabled(false);
            seznam.addView(c);
            rubriky.put(r[0], c);
        }
        temata = findViewById(R.id.temata);
        slova = findViewById(R.id.slova);
        mobilniData = findViewById(R.id.mobilniData);
        temata.setText(u.temata());
        slova.setText(u.slova());
        mobilniData.setChecked(u.iMobilniData());
        interval = findViewById(R.id.interval);
        interval.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, POPISY_INTERVALU));
        for (int i = 0; i < Uloziste.INTERVALY.length; i++) if (Uloziste.INTERVALY[i] == u.intervalMinut()) interval.setSelection(i);
        findViewById(R.id.skryt).setOnClickListener(v -> {
            EditText novy = findViewById(R.id.novyZdroj);
            if (novy.getText().toString().isBlank()) return;
            u.skryjZdroj(novy.getText().toString());
            novy.setText("");
            ukazSkryte();
            ZpravyWidget.prekresli(this);
        });
        findViewById(R.id.ulozit).setOnClickListener(v -> uloz());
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

    private void uloz() {
        Set<String> vybrane = new HashSet<>();
        for (Map.Entry<String, CheckBox> e : rubriky.entrySet()) if (e.getValue().isChecked()) vybrane.add(e.getKey());
        if (vybrane.isEmpty() && temata.getText().toString().isBlank()) {
            Toast.makeText(this, "Vyber aspoň jednu rubriku nebo zadej téma", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            u.ulozNastaveni(u.nastaveni().put("rubriky", new JSONArray(vybrane)).put("temata", temata.getText().toString())
                .put("slova", slova.getText().toString()).put("mobilniData", mobilniData.isChecked())
                .put("intervalMinut", Uloziste.INTERVALY[interval.getSelectedItemPosition()]));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        ObnovaJob.naplanuj(this);
        ZpravyWidget.obnov(this);
        obnovit = false;
        Toast.makeText(this, "Uloženo, zprávy se obnovují", Toast.LENGTH_SHORT).show();
        finish();
    }
}
