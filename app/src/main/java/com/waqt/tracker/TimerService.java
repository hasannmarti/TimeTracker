package com.waqt.tracker;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Runs in the background while a timer is active: shows the countdown in the
 * notification panel and plays the alarm sound when the time is up.
 */
public class TimerService extends Service {

    static final String ACTION_UPDATE = "com.waqt.tracker.UPDATE";
    static final String ACTION_RING = "com.waqt.tracker.RING";
    static final String ACTION_STOP_RING = "com.waqt.tracker.STOP_RING";
    static final String ACTION_STOP = "com.waqt.tracker.STOP";

    static final String EXTRA_TITLE = "title";
    static final String EXTRA_SUB = "sub";
    static final String EXTRA_END = "end";
    static final String EXTRA_LABEL = "label";

    private static final int NOTIF_ONGOING = 1;
    private static final int NOTIF_RING = 2;
    private static final String CH_TIMER = "timer";
    private static final String CH_RING = "ring";
    private static final String APP_NAME = "متتبع الوقت";

    private MediaPlayer player;
    private boolean foreground;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);

        NotificationChannel timer =
                new NotificationChannel(CH_TIMER, "العداد", NotificationManager.IMPORTANCE_LOW);
        timer.setSound(null, null);
        timer.setShowBadge(false);

        NotificationChannel ring =
                new NotificationChannel(CH_RING, "التنبيهات", NotificationManager.IMPORTANCE_HIGH);
        ring.setSound(null, null);
        ring.enableVibration(false);

        nm.createNotificationChannel(timer);
        nm.createNotificationChannel(ring);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_UPDATE.equals(action)) {
            startForegroundCompat(ongoing(
                    intent.getStringExtra(EXTRA_TITLE),
                    intent.getStringExtra(EXTRA_SUB),
                    intent.getLongExtra(EXTRA_END, 0L)));
        } else if (ACTION_RING.equals(action)) {
            String label = intent.getStringExtra(EXTRA_LABEL);
            startForegroundCompat(ongoing(label, "انتهى الوقت", 0L));
            startRinging(label);
        } else if (ACTION_STOP_RING.equals(action)) {
            stopRinging();
            if (!foreground) stopSelf();
        } else if (ACTION_STOP.equals(action)) {
            stopRinging();
            foreground = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundCompat(Notification n) {
        foreground = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ONGOING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ONGOING, n);
        }
    }

    private Notification ongoing(String title, String sub, long endMs) {
        Notification.Builder b = new Notification.Builder(this, CH_TIMER)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title != null ? title : APP_NAME)
                .setContentText(sub != null ? sub : "")
                .setContentIntent(openApp())
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (endMs > 0) {
            b.setWhen(endMs).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        } else {
            b.setShowWhen(false);
        }
        return b.build();
    }

    private Notification ringNotice(String label) {
        return new Notification.Builder(this, CH_RING)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(label != null ? label : APP_NAME)
                .setContentText("انتهى الوقت. افتح التطبيق لإيقاف الجرس")
                .setContentIntent(openApp())
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void startRinging(String label) {
        if (player == null) {
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                player.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
                player.setLooping(true);
                player.prepare();
                player.start();
            } catch (Exception e) {
                releasePlayer();
            }
        }
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) {
            v.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 300, 600, 1200}, 0));
        }
        getSystemService(NotificationManager.class).notify(NOTIF_RING, ringNotice(label));
    }

    private void stopRinging() {
        releasePlayer();
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null) v.cancel();
        getSystemService(NotificationManager.class).cancel(NOTIF_RING);
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                if (player.isPlaying()) player.stop();
            } catch (Exception ignored) {
            }
            player.release();
            player = null;
        }
    }

    @Override
    public void onDestroy() {
        stopRinging();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
