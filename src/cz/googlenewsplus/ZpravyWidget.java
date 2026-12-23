package cz.googlenewsplus;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.view.View;
import android.widget.RemoteViews;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Widget: posuvný seznam karet s obrázkem, titulkem a začátkem článku. */
public final class ZpravyWidget extends AppWidgetProvider {
    private static final String OBNOVIT = "cz.googlenewsplus.OBNOVIT";
    private static final Locale CS = new Locale("cs", "CZ");
    /** Průhlednost obrázku u přečtené karty. */
    static final int PRECTENA_ALFA = 110;

    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        ObnovaJob.naplanuj(ctx);
        if (new Uloziste(ctx).karty().isEmpty()) ObnovaJob.hned(ctx);
        prekresli(ctx);
    }

    @Override
    public void onDisabled(Context ctx) {
        ObnovaJob.zrus(ctx);
    }

    @Override
    public void onReceive(Context ctx, Intent i) {
        if (OBNOVIT.equals(i.getAction())) obnov(ctx);
        else super.onReceive(ctx, i);
    }

    static void obnov(Context ctx) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        String stav = stavRucni(ctx);
        CelaObrazovkaActivity.prekresli(stav);
        v.setTextViewText(R.id.stav, stav);
        v.setScrollPosition(R.id.seznam, 0);
        AppWidgetManager m = AppWidgetManager.getInstance(ctx);
        m.partiallyUpdateAppWidget(ids(ctx, m), v);
        ObnovaJob.hned(ctx);
    }

    /** Překreslí widget i otevřenou celou obrazovku. */
    static void prekresli(Context ctx) {
        vykresli(ctx, stav(ctx));
    }

    static void vykresli(Context ctx, String stav) {
        Uloziste u = new Uloziste(ctx);
        CelaObrazovkaActivity.prekresli(stav);
        AppWidgetManager m = AppWidgetManager.getInstance(ctx);
        int[] ids = ids(ctx, m);
        if (ids.length == 0) return;
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        v.setTextViewText(R.id.stav, stav);
        v.setOnClickPendingIntent(R.id.obnovit, PendingIntent.getBroadcast(ctx, 0,
            new Intent(ctx, ZpravyWidget.class).setAction(OBNOVIT), PendingIntent.FLAG_IMMUTABLE));
        v.setOnClickPendingIntent(R.id.nastaveni, PendingIntent.getActivity(ctx, 1,
            new Intent(ctx, NastaveniActivity.class), PendingIntent.FLAG_IMMUTABLE));
        v.setOnClickPendingIntent(R.id.cela, PendingIntent.getActivity(ctx, 3,
            new Intent(ctx, CelaObrazovkaActivity.class), PendingIntent.FLAG_IMMUTABLE));
        // šablona musí být měnitelná a proto mířit na vlastní aktivitu
        v.setPendingIntentTemplate(R.id.seznam, PendingIntent.getActivity(ctx, 2,
            new Intent(ctx, OtevriActivity.class), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setEmptyView(R.id.seznam, R.id.prazdno);
        v.setRemoteAdapter(R.id.seznam, seznam(ctx, u.karty()));
        m.updateAppWidget(ids, v);
    }

    private static int[] ids(Context ctx, AppWidgetManager m) {
        return m.getAppWidgetIds(new ComponentName(ctx, ZpravyWidget.class));
    }

    /** Stav po klepnutí na Obnovit, než se stahování rozběhne. */
    static String stavRucni(Context ctx) {
        boolean pripojeno = ctx.getSystemService(ConnectivityManager.class).getActiveNetwork() != null;
        return pripojeno ? "Obnovuji…" : "Bez připojení, obnovím hned po připojení";
    }

    /** Stav k zobrazení, dokud ruční obnova čeká nebo běží, tak její. */
    static String stav(Context ctx) {
        return ObnovaJob.cekaRucni(ctx) ? stavRucni(ctx) : stav(new Uloziste(ctx));
    }

    static String stav(Uloziste u) {
        String kdy = u.obnoveno() == 0 ? "" : "Obnoveno " + kdy(u.obnoveno());
        if (u.chyba().isEmpty()) return kdy;
        return u.chyba() + (kdy.isEmpty() ? "" : " · " + kdy.toLowerCase(CS));
    }

    private static RemoteViews.RemoteCollectionItems seznam(Context ctx, List<Uloziste.Karta> karty) {
        RemoteViews.RemoteCollectionItems.Builder b = new RemoteViews.RemoteCollectionItems.Builder()
            .setHasStableIds(true).setViewTypeCount(1);
        for (Uloziste.Karta k : karty) {
            RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.karta);
            // karty se při posouvání používají znovu, proto se vše nastavuje pokaždé
            v.setViewVisibility(R.id.obrazek, k.obrazek.isEmpty() ? View.GONE : View.VISIBLE);
            if (!k.obrazek.isEmpty()) v.setImageViewUri(R.id.obrazek, Uloziste.uriObrazku(k.obrazek));
            v.setInt(R.id.obrazek, "setImageAlpha", k.prectena ? PRECTENA_ALFA : 255);
            v.setTextViewText(R.id.titulek, k.titulek);
            // barvy z prostředků, aby platily i po přepnutí tmavého režimu
            v.setColor(R.id.titulek, "setTextColor", k.prectena ? R.color.text_precteny : R.color.text);
            v.setColor(R.id.perex, "setTextColor", k.prectena ? R.color.text_precteny : R.color.text_vedlejsi);
            v.setViewVisibility(R.id.perex, k.perex.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.perex, k.perex);
            v.setTextViewText(R.id.zdroj, zdroj(k));
            v.setViewVisibility(R.id.jinde, k.jinde.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.jinde, jinde(k));
            v.setOnClickFillInIntent(R.id.karta, new Intent().putExtra(OtevriActivity.ID, k.id).putExtra(OtevriActivity.ODKAZ, k.odkaz));
            v.setOnClickFillInIntent(R.id.jinde, new Intent().putExtra(OtevriActivity.ID, k.id)
                .putExtra(NabidkaActivity.DRUH, NabidkaActivity.JINDE));
            v.setOnClickFillInIntent(R.id.vic, new Intent().putExtra(OtevriActivity.ID, k.id)
                .putExtra(NabidkaActivity.DRUH, NabidkaActivity.MOZNOSTI));
            b.addItem(k.id.hashCode(), v);
        }
        return b.build();
    }

    static String zdroj(Uloziste.Karta k) {
        return k.zdroj + " · " + kdy(k.cas);
    }

    static String jinde(Uloziste.Karta k) {
        Set<String> zdroje = new LinkedHashSet<>();
        for (Uloziste.Karta j : k.jinde) zdroje.add(j.zdroj);
        return "Píší i: " + String.join(", ", zdroje);
    }

    /** Skutečný čas místo „před 2 h“, aby údaj platil i dlouho po poslední obnově. */
    static String kdy(long ms) {
        ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());
        boolean dnes = t.toLocalDate().equals(LocalDate.now());
        return t.format(DateTimeFormatter.ofPattern(dnes ? "H:mm" : "E d. M. H:mm", CS));
    }
}
