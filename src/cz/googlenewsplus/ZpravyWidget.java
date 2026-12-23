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
import java.util.List;
import java.util.Locale;

/** Widget: posuvný seznam karet s obrázkem, titulkem a začátkem článku. */
public final class ZpravyWidget extends AppWidgetProvider {
    private static final String OBNOVIT = "cz.googlenewsplus.OBNOVIT";
    private static final Locale CS = new Locale("cs", "CZ");

    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        boolean prazdny = new Uloziste(ctx).karty().isEmpty();
        vykresli(ctx, prazdny);
        ObnovaJob.naplanuj(ctx);
        if (prazdny) ObnovaJob.hned(ctx);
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
    static void vykresli(Context ctx, boolean obnovujeSe) {
        Uloziste u = new Uloziste(ctx);
        String stav = obnovujeSe ? "Obnovuji…" : stav(u);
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
            v.setTextViewText(R.id.titulek, k.titulek);
            v.setViewVisibility(R.id.perex, k.perex.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.perex, k.perex);
            v.setTextViewText(R.id.zdroj, zdroj(k));
            v.setOnClickFillInIntent(R.id.karta, new Intent().putExtra(OtevriActivity.ODKAZ, k.odkaz));
            b.addItem(k.id.hashCode(), v);
        }
        return b.build();
    }

    static String zdroj(Uloziste.Karta k) {
        return k.zdroj + " · " + kdy(k.cas);
    }

    /** Skutečný čas místo „před 2 h“, aby údaj platil i dlouho po poslední obnově. */
    static String kdy(long ms) {
        ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());
        boolean dnes = t.toLocalDate().equals(LocalDate.now());
        return t.format(DateTimeFormatter.ofPattern(dnes ? "H:mm" : "E d. M. H:mm", CS));
    }
}
