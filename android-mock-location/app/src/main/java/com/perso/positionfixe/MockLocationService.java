package com.perso.positionfixe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Service au premier plan qui pousse la position fictive chaque seconde sur les
 * fournisseurs GPS / réseau / fused, et qui reste actif jusqu'à "Désactiver".
 */
public class MockLocationService extends Service {
    static final String ACTION_START = "com.perso.positionfixe.START";
    static final String ACTION_STOP = "com.perso.positionfixe.STOP";
    static final String EXTRA_LAT = "lat";
    static final String EXTRA_LON = "lon";

    private static final String CHANNEL_ID = "silencieux";
    private static final int NOTIF_ID = 1;
    private static final long INTERVAL_MS = 1000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final List<String> providers = new ArrayList<>();
    private LocationManager lm;
    private PowerManager.WakeLock wakeLock;
    private double lat, lon;
    private boolean running;

    static void start(Context c, double lat, double lon) {
        Intent i = new Intent(c, MockLocationService.class)
                .setAction(ACTION_START)
                .putExtra(EXTRA_LAT, lat)
                .putExtra(EXTRA_LON, lon);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void stop(Context c) {
        Prefs.setActive(c, false);
        c.startService(new Intent(c, MockLocationService.class).setAction(ACTION_STOP));
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            pushLocation();
            handler.postDelayed(this, INTERVAL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            // startForeground est requis même pour s'arrêter si on vient d'être lancé via startForegroundService.
            startInForeground();
            Prefs.setActive(this, false);
            shutdown();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && intent.hasExtra(EXTRA_LAT)) {
            lat = intent.getDoubleExtra(EXTRA_LAT, 0);
            lon = intent.getDoubleExtra(EXTRA_LON, 0);
        } else if (Prefs.hasCoords(this) && Prefs.isActive(this)) {
            // Redémarrage automatique par le système (START_STICKY) : on reprend la dernière position.
            lat = Prefs.lat(this);
            lon = Prefs.lon(this);
        } else {
            startInForeground();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        startInForeground();

        try {
            setupProviders();
        } catch (SecurityException e) {
            Toast.makeText(this,
                    "Choisis « Position Fixe » comme application de position fictive dans les options développeur",
                    Toast.LENGTH_LONG).show();
            Prefs.setActive(this, false);
            shutdown();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        Prefs.save(this, lat, lon, true);
        acquireWakeLock();
        if (!running) {
            running = true;
            handler.post(tick);
        } else {
            pushLocation();
        }
        return START_STICKY;
    }

    private void setupProviders() {
        if (providers.isEmpty()) {
            List<String> wanted = new ArrayList<>();
            wanted.add(LocationManager.GPS_PROVIDER);
            wanted.add(LocationManager.NETWORK_PROVIDER);
            if (Build.VERSION.SDK_INT >= 31) wanted.add(LocationManager.FUSED_PROVIDER);

            for (String p : wanted) {
                try { lm.removeTestProvider(p); } catch (IllegalArgumentException ignored) { }
                try {
                    lm.addTestProvider(p, false, false, false, false, true, true, true,
                            Criteria.POWER_LOW, Criteria.ACCURACY_FINE);
                    lm.setTestProviderEnabled(p, true);
                    providers.add(p);
                } catch (IllegalArgumentException ignored) {
                    // Fournisseur absent sur cet appareil : on l'ignore.
                }
            }
        }
        pushLocation(); // lève SecurityException si l'appli n'est pas sélectionnée
    }

    private void pushLocation() {
        for (String p : providers) {
            Location l = new Location(p);
            // Micro-variation (< 1 m) pour un signal plus naturel.
            l.setLatitude(lat + (random.nextDouble() - 0.5) * 0.000008);
            l.setLongitude(lon + (random.nextDouble() - 0.5) * 0.000008);
            l.setAltitude(35 + random.nextDouble());
            l.setAccuracy(3f + random.nextFloat() * 2f);
            l.setSpeed(0f);
            l.setBearing(0f);
            l.setTime(System.currentTimeMillis());
            l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            if (Build.VERSION.SDK_INT >= 26) {
                l.setVerticalAccuracyMeters(4f);
                l.setSpeedAccuracyMetersPerSecond(0.1f);
                l.setBearingAccuracyDegrees(1f);
            }
            try {
                lm.setTestProviderLocation(p, l);
            } catch (IllegalArgumentException e) {
                // Fournisseur retiré par le système : on le recrée au prochain passage.
                providers.clear();
                try { setupProviders(); } catch (Exception ignored) { }
                return;
            }
        }
    }

    private void shutdown() {
        running = false;
        handler.removeCallbacks(tick);
        if (lm != null) {
            for (String p : providers) {
                try { lm.setTestProviderEnabled(p, false); } catch (Exception ignored) { }
                try { lm.removeTestProvider(p); } catch (Exception ignored) { }
            }
        }
        providers.clear();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PositionFixe::mock");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void startInForeground() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Service (silencieux)",
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.enableLights(false);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this).setPriority(Notification.PRIORITY_MIN);
        }

        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, MockLocationService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);

        return b.setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Position fixée")
                .setContentText(String.format(Locale.US, "%.6f, %.6f", lat, lon))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Désactiver", stop).build())
                .build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // On ne s'arrête PAS quand l'appli est balayée des applis récentes.
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
