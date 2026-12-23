package cz.googlenewsplus;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Bundle;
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

/** Jediná obrazovka aplikace: rubriky, vlastní témata a skryté zdroje. */
public final class NastaveniActivity extends Activity {
    /** Nabízené intervaly obnovy v minutách, méně než 15 Android nedovolí. */
    private static final int[] INTERVALY = {15, 30, 60, 120, 240};
    private static final String[] POPISY_INTERVALU =
        {"Každých 15 minut", "Každých 30 minut", "Každou hodinu", "Každé 2 hodiny", "Každé 4 hodiny"};

    private final Map<String, CheckBox> rubriky = new LinkedHashMap<>();
    private Uloziste u;
    private EditText temata, skryte;
    private CheckBox mobilniData;
    private Spinner interval;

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
        skryte = findViewById(R.id.skryte);
        mobilniData = findViewById(R.id.mobilniData);
        temata.setText(u.temata());
        skryte.setText(u.skryte());
        mobilniData.setChecked(u.iMobilniData());
        interval = findViewById(R.id.interval);
        interval.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, POPISY_INTERVALU));
        for (int i = 0; i < INTERVALY.length; i++) if (INTERVALY[i] == u.intervalMinut()) interval.setSelection(i);
        findViewById(R.id.ulozit).setOnClickListener(v -> uloz());
    }

    @Override
    protected void onResume() {
        super.onResume();
        ((TextView) findViewById(R.id.spotreba)).setText(u.spotreba());
    }

    private void uloz() {
        Set<String> vybrane = new HashSet<>();
        for (Map.Entry<String, CheckBox> e : rubriky.entrySet()) if (e.getValue().isChecked()) vybrane.add(e.getKey());
        if (vybrane.isEmpty() && temata.getText().toString().isBlank()) {
            Toast.makeText(this, "Vyber aspoň jednu rubriku nebo zadej téma", Toast.LENGTH_LONG).show();
            return;
        }
        u.ulozNastaveni(vybrane, temata.getText().toString(), skryte.getText().toString(), mobilniData.isChecked(),
            INTERVALY[interval.getSelectedItemPosition()]);
        ObnovaJob.naplanuj(this);
        ZpravyWidget.obnov(this);
        Toast.makeText(this, "Uloženo, zprávy se obnovují", Toast.LENGTH_SHORT).show();
        finish();
    }
}
