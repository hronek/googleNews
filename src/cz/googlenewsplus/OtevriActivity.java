package cz.googlenewsplus;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Neviditelný mezikrok: otevře článek z karty v prohlížeči. */
public final class OtevriActivity extends Activity {
    static final String ODKAZ = "odkaz";

    @Override
    protected void onCreate(Bundle stav) {
        super.onCreate(stav);
        otevri(this, getIntent().getStringExtra(ODKAZ));
        finish();
    }

    static void otevri(Activity a, String odkaz) {
        if (odkaz == null || !odkaz.matches("https?://.+")) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(odkaz)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "V telefonu není prohlížeč", Toast.LENGTH_LONG).show();
        }
    }
}
