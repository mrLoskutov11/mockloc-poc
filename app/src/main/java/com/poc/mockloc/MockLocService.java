package com.poc.mockloc;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

public class MockLocService extends Service {

    public static final String ACTION_STOP = "com.poc.mockloc.STOP";
    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LON = "lon";

    private static final String CHANNEL_ID = "mock";
    private static final long INTERVAL_MS = 1000;
    private static final String[] PROVIDERS = {"gps", "network", "fused"};

    private final Handler handler = new Handler(Looper.getMainLooper());

    private LocationManager lm;
    private volatile double lat;
    private volatile double lon;
    private volatile boolean running;

    private final Runnable push = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            for (String p : PROVIDERS) {
                try {
                    lm.setTestProviderLocation(p, makeLocation(p));
                } catch (Exception ignored) {
                }
            }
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
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopMock();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            lat = intent.getDoubleExtra(EXTRA_LAT, 48.858370);
            lon = intent.getDoubleExtra(EXTRA_LON, 2.294481);
        }
        startForegroundWithNotification();
        setupProviders();
        running = true;
        handler.removeCallbacks(push);
        handler.post(push);
        return START_STICKY;
    }

    private void setupProviders() {
        for (String p : PROVIDERS) {
            try {
                lm.removeTestProvider(p);
            } catch (Exception ignored) {
            }
            try {
                if ("gps".equals(p)) {
                    lm.addTestProvider(p, false, true, false, false, true, true, true,
                            Criteria.POWER_HIGH, Criteria.ACCURACY_FINE);
                } else if ("fused".equals(p)) {
                    lm.addTestProvider(p, false, false, false, false, true, true, true,
                            Criteria.POWER_LOW, Criteria.ACCURACY_FINE);
                } else {
                    lm.addTestProvider(p, true, false, true, false, false, false, false,
                            Criteria.POWER_LOW, Criteria.ACCURACY_COARSE);
                }
                lm.setTestProviderEnabled(p, true);
            } catch (SecurityException e) {
                stopMock();
                return;
            }
        }
    }

    private Location makeLocation(String provider) {
        Location l = new Location(provider);
        l.setLatitude(lat);
        l.setLongitude(lon);
        l.setAltitude(3.0);
        l.setAccuracy(3.0f);
        l.setSpeed(0.01f);
        l.setBearing(1.0f);
        l.setTime(System.currentTimeMillis());
        l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        l.setBearingAccuracyDegrees(0.1f);
        l.setVerticalAccuracyMeters(0.1f);
        l.setSpeedAccuracyMetersPerSecond(0.01f);
        return l;
    }

    private void startForegroundWithNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "mock location",
                NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID);
        b.setContentTitle("Mock location active")
                .setContentText(String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon))
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(1, n);
        }
    }

    private void stopMock() {
        running = false;
        handler.removeCallbacks(push);
        if (lm != null) {
            for (String p : PROVIDERS) {
                try {
                    lm.removeTestProvider(p);
                } catch (Exception ignored) {
                }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(push);
        if (lm != null) {
            for (String p : PROVIDERS) {
                try {
                    lm.removeTestProvider(p);
                } catch (Exception ignored) {
                }
            }
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
