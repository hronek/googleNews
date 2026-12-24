package cz.googlenewsplus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** Oznámení o nových zprávách k tématům uživatele. Ve výchozím stavu vypnuté. */
final class Upozorneni {
    private static final String KANAL = "temata";
    /** Starší články nejsou novinka, i když je Google najde až teď. */
    private static final long CERSTVE_MS = 12 * 3600_000L;

    private Upozorneni() {
    }

    /** Po obnově zjistí nové zprávy k tématům. @param ukazat false = jen si je zapamatovat, uživatel se právě dívá */
    static void zpracuj(Context ctx, Uloziste u, boolean ukazat) {
        long ted = System.currentTimeMillis();
        JSONObject zname = u.oznamene(), nove = new JSONObject();
        List<Uloziste.Karta> karty = u.karty();
        try {
            if (u.upozorneni()) {
                for (String tema : Uloziste.radky(u.temata())) {
                    // první obnova s tématem jen zapamatuje, co už vyšlo
                    JSONObject stare = zname.optJSONObject(tema);
                    JSONObject videne = stare == null ? new JSONObject() : stare;
                    List<Uloziste.Karta> novinky = new ArrayList<>();
                    for (Uloziste.Karta k : karty) {
                        if (!k.zalozky.contains(Zpravy.TEMA + tema)) continue;
                        String klic = Zpravy.zjednodus(k.titulek); // ID se liší podle toho, jestli zpráva přišla z Googlu nebo ze zálohy
                        if (!videne.has(klic) && stare != null && !k.seda() && ted - k.cas < CERSTVE_MS) novinky.add(k);
                        videne.put(klic, ted);
                    }
                    nove.put(tema, Uloziste.bezStarych(videne, ted));
                    if (ukazat && !novinky.isEmpty()) ukaz(ctx, tema, novinky);
                }
            }
            u.ulozOznamene(nove);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void ukaz(Context ctx, String tema, List<Uloziste.Karta> novinky) {
        NotificationManager m = ctx.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(KANAL, "Moje témata", NotificationManager.IMPORTANCE_DEFAULT));
        Notification.InboxStyle vsechny = new Notification.InboxStyle();
        for (Uloziste.Karta k : novinky) vsechny.addLine(k.titulek);
        PendingIntent otevrit = PendingIntent.getActivity(ctx, tema.hashCode(), CelaObrazovkaActivity.zamer(ctx, Zpravy.TEMA + tema),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        m.notify(tema, 1, new Notification.Builder(ctx, KANAL).setSmallIcon(R.drawable.ic_oznameni)
            .setContentTitle(novinky.size() == 1 ? Tema.nazev(tema) : Tema.nazev(tema) + " (" + novinky.size() + ")").setContentText(novinky.get(0).titulek)
            .setStyle(novinky.size() == 1 ? new Notification.BigTextStyle().bigText(novinky.get(0).titulek) : vsechny)
            .setContentIntent(otevrit).setAutoCancel(true).build());
    }
}
