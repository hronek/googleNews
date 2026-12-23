package cz.googlenewsplus;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Neviditelný mezikrok po klepnutí ve widgetu: otevře článek v prohlížeči, nebo nabídku ke kartě. */
public final class OtevriActivity extends Activity {
    static final String ID = "id", ODKAZ = "odkaz";

    @Override
    protected void onCreate(Bundle stav) {
        super.onCreate(stav);
        Intent i = getIntent();
        if (i.hasExtra(NabidkaActivity.DRUH)) startActivity(new Intent(this, NabidkaActivity.class).putExtras(i));
        else otevri(this, i.getStringExtra(ID), i.getStringExtra(ODKAZ));
        finish();
    }

    /** Otevře článek a kartu označí jako přečtenou. */
    static void otevri(Activity a, String id, String odkaz) {
        if (id == null || odkaz == null || !odkaz.matches("https?://.+")) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(odkaz)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "V telefonu není prohlížeč", Toast.LENGTH_LONG).show();
            return;
        }
        new Uloziste(a).oznacPrectenou(id, true);
        ZpravyWidget.prekresli(a);
    }
}
