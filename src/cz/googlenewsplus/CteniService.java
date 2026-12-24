package cz.googlenewsplus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Čte nahlas nepřečtené zprávy ze záložky, nebo jednu vybranou, i se zhasnutým displejem. Hlas z telefonu se převádí do souboru a přehrává ho sama tato
 * služba: Android 17 zvuk z pozadí umlčí každé aplikaci bez služby v popředí, a hlasy běží v jiné aplikaci.
 */
public final class CteniService extends Service {
    private static final String TAG = "ZpravyPlus", KANAL = "cteni", ZALOZKA = "zalozka", ID = "id";
    private static final String DALSI = "cz.googlenewsplus.DALSI", ZASTAVIT = "cz.googlenewsplus.ZASTAVIT";
    private static final AudioAttributes ZVUK = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();

    private static volatile boolean bezi;

    private final Handler hlavni = new Handler(Looper.getMainLooper());
    private Uloziste u;
    private List<Uloziste.Karta> karty;
    private TextToSpeech hlas;
    private MediaPlayer prehravac;
    private AudioFocusRequest zadost;
    private PowerManager.WakeLock bdeni;
    /** Která zpráva se čte a do které jsou připravené zvuky. */
    private int ted, pripraveno = -1;
    private boolean pozastaveno;

    private final BroadcastReceiver odpojenaSluchatka = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent i) {
            stopSelf();
        }
    };

    static boolean bezi() {
        return bezi;
    }

    /** Volat jen z otevřené obrazovky, z pozadí Android službu spustit nedovolí. */
    static void spust(Context ctx, String zalozka) {
        ctx.startForegroundService(new Intent(ctx, CteniService.class).putExtra(ZALOZKA, zalozka));
    }

    /** Přečte jednu zprávu, i už přečtenou. Co se právě čte, skončí. */
    static void spustJednu(Context ctx, String id) {
        if (bezi) zastav(ctx);
        ctx.startForegroundService(new Intent(ctx, CteniService.class).putExtra(ID, id));
    }

    static void zastav(Context ctx) {
        ctx.stopService(new Intent(ctx, CteniService.class));
    }

    @Override
    public int onStartCommand(Intent i, int priznaky, int id) {
        if (ZASTAVIT.equals(i.getAction())) stopSelf();
        else if (DALSI.equals(i.getAction())) dalsi();
        else if (karty == null) zacni(i.getStringExtra(ZALOZKA), i.getStringExtra(ID));
        return START_NOT_STICKY;
    }

    /** @param id jen tahle zpráva, null = nepřečtené ze záložky */
    private void zacni(String zalozka, String id) {
        u = new Uloziste(this);
        karty = new ArrayList<>();
        if (id == null) {
            karty = u.zalozka(zalozka);
            karty.removeIf(k -> k.prectena);
        } else if (u.karta(id) != null) karty.add(u.karta(id));
        getSystemService(NotificationManager.class)
            .createNotificationChannel(new NotificationChannel(KANAL, "Čtení nahlas", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, oznameni(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        if (karty.isEmpty()) {
            konec(id == null ? "Žádné nepřečtené zprávy tu nejsou" : "Zpráva už v seznamu není");
            return;
        }
        nastavBezi(true);
        bdeni = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zpravyplus:cteni");
        bdeni.acquire(2 * 3600_000L);
        registerReceiver(odpojenaSluchatka, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED);
        zadost = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(ZVUK).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(this::zmenaZvuku, hlavni).build();
        if (getSystemService(AudioManager.class).requestAudioFocus(zadost) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            konec("Zvuk teď používá jiná aplikace");
            return;
        }
        hlas = new TextToSpeech(this, stav -> hlavni.post(() -> hlasPripraven(stav)));
    }

    private void hlasPripraven(int stav) {
        if (hlas == null) return; // mezitím zastaveno
        if (stav != TextToSpeech.SUCCESS || hlas.setLanguage(new Locale("cs", "CZ")) < TextToSpeech.LANG_AVAILABLE) {
            CelaObrazovkaActivity.chybiHlas();
            konec("V telefonu chybí český hlas");
            return;
        }
        hlas.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
            }

            @Override
            public void onDone(String id) {
                hlavni.post(() -> pripraven(Integer.parseInt(id)));
            }

            @Override
            public void onError(String id) {
                hlavni.post(() -> konec("Hlas z telefonu nefunguje"));
            }
        });
        priprav(0);
    }

    /** Převede zprávu na zvuk. Připravuje se vždy o jednu napřed, aby mezi zprávami nebylo ticho. */
    private void priprav(int i) {
        if (hlas == null || i >= karty.size()) return;
        Uloziste.Karta k = karty.get(i);
        String text = k.zdroj + ". " + k.titulek + ". " + k.perex.replace("…", ".");
        if (hlas.synthesizeToFile(text, null, soubor(i), String.valueOf(i)) != TextToSpeech.SUCCESS) konec("Hlas z telefonu nefunguje");
    }

    private File soubor(int i) {
        return new File(getCacheDir(), "cteni" + i % 3 + ".wav");
    }

    private void pripraven(int i) {
        if (hlas == null) return;
        pripraveno = i;
        if (i == ted && prehravac == null) prehraj();
    }

    private void prehraj() {
        try {
            prehravac = new MediaPlayer();
            prehravac.setAudioAttributes(ZVUK);
            prehravac.setDataSource(soubor(ted).getPath());
            prehravac.setOnCompletionListener(p -> dalsi());
            prehravac.prepare();
            if (!pozastaveno) prehravac.start();
        } catch (IOException e) {
            Log.w(TAG, "Zvuk nejde přehrát", e);
            konec("Zprávu nejde přehrát");
            return;
        }
        getSystemService(NotificationManager.class).notify(1, oznameni());
        priprav(ted + 1);
    }

    /** Přejde na další zprávu, přečtená i přeskočená zešedne, aby příště čtení pokračovalo za ní. */
    private void dalsi() {
        if (karty == null || hlas == null) return;
        if (prehravac == null) return; // zvuk se teprve připravuje
        prehravac.release();
        prehravac = null;
        u.oznacPrectenou(karty.get(ted).id, false);
        ZpravyWidget.prekresli(this);
        if (++ted >= karty.size()) konec("To je všechno");
        else if (pripraveno >= ted) prehraj();
    }

    private void zmenaZvuku(int zmena) {
        if (zmena == AudioManager.AUDIOFOCUS_LOSS) {
            stopSelf(); // uživatel pustil něco jiného
            return;
        }
        pozastaveno = zmena != AudioManager.AUDIOFOCUS_GAIN; // hovor nebo hlášení navigace
        if (prehravac == null) return;
        if (pozastaveno) prehravac.pause();
        else prehravac.start();
    }

    private Notification oznameni() {
        Notification.Builder b = new Notification.Builder(this, KANAL).setSmallIcon(R.drawable.ic_oznameni).setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, CelaObrazovkaActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .addAction(akce("Další", DALSI, 1)).addAction(akce("Zastavit", ZASTAVIT, 2));
        if (ted < karty.size()) b.setContentTitle("Čtu zprávu " + (ted + 1) + " z " + karty.size()).setContentText(karty.get(ted).titulek);
        return b.build();
    }

    private Notification.Action akce(String popis, String akce, int kod) {
        return new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_oznameni), popis, PendingIntent.getService(this, kod,
            new Intent(this, CteniService.class).setAction(akce), PendingIntent.FLAG_IMMUTABLE)).build();
    }

    private void konec(String proc) {
        Toast.makeText(this, proc, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private static void nastavBezi(boolean b) {
        bezi = b;
        CelaObrazovkaActivity.cteniZmeneno();
    }

    @Override
    public void onDestroy() {
        if (hlas != null) hlas.shutdown();
        hlas = null;
        if (prehravac != null) prehravac.release();
        prehravac = null;
        if (zadost != null) getSystemService(AudioManager.class).abandonAudioFocusRequest(zadost);
        if (bdeni != null) {
            unregisterReceiver(odpojenaSluchatka);
            if (bdeni.isHeld()) bdeni.release();
        }
        for (int i = 0; i < 3; i++) soubor(i).delete();
        nastavBezi(false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
