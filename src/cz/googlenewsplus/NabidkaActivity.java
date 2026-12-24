package cz.googlenewsplus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.widget.ArrayAdapter;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Okno nad widgetem nebo celou obrazovkou: nabídka ke kartě, nebo seznam dalších článků o téže události. */
public final class NabidkaActivity extends Activity {
    static final String DRUH = "druh", MOZNOSTI = "moznosti", JINDE = "jinde";

    static Intent zamer(Context ctx, String druh, String id) {
        return new Intent(ctx, NabidkaActivity.class).putExtra(DRUH, druh).putExtra(OtevriActivity.ID, id);
    }

    @Override
    protected void onCreate(Bundle stav) {
        super.onCreate(stav);
        Uloziste u = new Uloziste(this);
        Uloziste.Karta k = u.karta(getIntent().getStringExtra(OtevriActivity.ID));
        if (k == null) { // obnova mezitím kartu nahradila
            finish();
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        if (JINDE.equals(getIntent().getStringExtra(DRUH))) jinde(b, k);
        else moznosti(b, u, k);
        b.setOnDismissListener(d -> finish()).show();
    }

    private void moznosti(AlertDialog.Builder b, Uloziste u, Uloziste.Karta k) {
        List<String> popisy = new ArrayList<>();
        List<Runnable> akce = new ArrayList<>();
        boolean ulozena = u.jeUlozena(k.id);
        popisy.add(ulozena ? "Odebrat z uložených" : "Uložit na později");
        akce.add(() -> {
            try {
                if (ulozena) u.odeberUlozenou(k.id);
                else u.ulozNaPozdeji(k);
                Toast.makeText(this, ulozena ? "Odebráno" : "Najdeš ho v záložce Uložené", Toast.LENGTH_SHORT).show();
            } catch (IOException e) {
                Toast.makeText(this, "Článek nejde uložit", Toast.LENGTH_LONG).show();
            }
            ZpravyWidget.prekresli(this);
        });
        popisy.add("Přečíst nahlas");
        akce.add(() -> CteniService.spustJednu(this, k.id));
        if (CteniService.bezi()) {
            popisy.add("Zastavit čtení");
            akce.add(() -> CteniService.zastav(this));
        }
        popisy.add("Sdílet");
        akce.add(() -> sdilej(k));
        popisy.add("Skrýt zdroj " + k.zdroj);
        akce.add(() -> {
            u.skryjZdroj(k.zdroj);
            ZpravyWidget.prekresli(this);
            Toast.makeText(this, k.zdroj + " se už neukáže. Vrátit ho jde v nastavení.", Toast.LENGTH_LONG).show();
        });
        b.setTitle(k.titulek).setItems(popisy.toArray(new String[0]), (d, i) -> akce.get(i).run());
    }

    private void jinde(AlertDialog.Builder b, Uloziste.Karta k) {
        ArrayAdapter<CharSequence> clanky = new ArrayAdapter<>(this, R.layout.radek_jinde);
        for (Uloziste.Karta j : k.jinde) {
            SpannableStringBuilder s = new SpannableStringBuilder(j.zdroj);
            s.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            clanky.add(s.append("\n").append(j.titulek));
        }
        b.setTitle("Píší o tom i").setAdapter(clanky, (d, i) -> OtevriActivity.otevri(this, k.id, k.jinde.get(i).odkaz));
    }

    private void sdilej(Uloziste.Karta k) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, k.titulek)
            .putExtra(Intent.EXTRA_TEXT, k.titulek + "\n" + k.odkaz);
        startActivity(Intent.createChooser(i, null));
    }
}
