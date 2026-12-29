package com.bottleowatah.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import java.util.Calendar;
import java.util.Locale;

public class ReminderScheduler {
    public static final String PREFS_NAME = "bottleowatah_prefs";
    public static final String KEY_START_TIME = "start_time";
    public static final String KEY_END_TIME = "end_time";
    public static final String KEY_INTERVAL_MIN = "interval_min";
    public static final String KEY_GLASS_ML = "glass_ml";
    public static final String KEY_ENABLED = "reminders_enabled";

    // New channel ID so Android applies upgraded IMPORTANCE_HIGH + lockscreen + sound settings
    public static final String CHANNEL_ID = "bottleowatah_reminders_v2";
    public static final String ACTION_WATER_REMINDER = "com.bottleowatah.app.ACTION_WATER_REMINDER";
    public static final String ACTION_TEST_DELAYED = "com.bottleowatah.app.ACTION_TEST_DELAYED";
    public static final String ACTION_LOG_FROM_NOTIF = "com.bottleowatah.app.ACTION_LOG_FROM_NOTIF";
    public static final String EXTRA_SLOT_LABEL = "slot_label";
    public static final String EXTRA_NOTIF_ID = "notif_id";

    private static final int ALARM_REQUEST_CODE = 4010;
    private static final int TEST_ALARM_REQUEST_CODE = 4099;

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null) return;

            NotificationChannel existing = manager.getNotificationChannel(CHANNEL_ID);
            if (existing != null) return;

            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Water Reminders",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("High-priority drink water reminders on home screen and lock screen");
            channel.enableVibration(true);
            channel.setVibrationPattern(new long[]{0, 220, 120, 220});
            channel.enableLights(true);
            channel.setLightColor(0xFF0EA5E9);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            channel.setShowBadge(true);

            Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (soundUri != null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                channel.setSound(soundUri, attrs);
            }

            manager.createNotificationChannel(channel);
        }
    }

    public static void saveConfig(Context context, String startHHMM, String endHHMM, int intervalMin, int glassMl, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_START_TIME, startHHMM != null ? startHHMM : "10:00")
                .putString(KEY_END_TIME, endHHMM != null ? endHHMM : "22:00")
                .putInt(KEY_INTERVAL_MIN, Math.max(5, intervalMin))
                .putInt(KEY_GLASS_ML, Math.max(50, glassMl))
                .putBoolean(KEY_ENABLED, enabled)
                .apply();
    }

    public static int parseMinutes(String hhmm, int fallback) {
        if (hhmm == null || !hhmm.contains(":")) return fallback;
        try {
            String[] parts = hhmm.split(":");
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            return Math.max(0, Math.min(1439, h * 60 + m));
        } catch (Exception e) {
            return fallback;
        }
    }

    public static String formatTime12(int totalMinutes) {
        int wrapped = ((totalMinutes % 1440) + 1440) % 1440;
        int h24 = wrapped / 60;
        int m = wrapped % 60;
        String period = h24 >= 12 ? "PM" : "AM";
        int h12 = (h24 % 12 == 0) ? 12 : (h24 % 12);
        return String.format(Locale.US, "%d:%02d %s", h12, m, period);
    }

    public static void cancelReminders(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;
        Intent intent = new Intent(context, WaterReminderReceiver.class);
        intent.setAction(ACTION_WATER_REMINDER);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        alarmManager.cancel(pendingIntent);
    }

    public static void scheduleNextReminder(Context context) {
        ensureChannel(context);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_ENABLED, true)) {
            cancelReminders(context);
            return;
        }

        int startMin = parseMinutes(prefs.getString(KEY_START_TIME, "10:00"), 600);
        int endMin = parseMinutes(prefs.getString(KEY_END_TIME, "22:00"), 1320);
        int interval = Math.max(5, prefs.getInt(KEY_INTERVAL_MIN, 40));

        if (endMin < startMin) return;

        Calendar now = Calendar.getInstance();
        long nowMs = now.getTimeInMillis();

        int chosenSlotMin = -1;
        Calendar trigger = (Calendar) now.clone();
        trigger.set(Calendar.SECOND, 0);
        trigger.set(Calendar.MILLISECOND, 0);

        for (int t = startMin; t <= endMin; t += interval) {
            trigger.set(Calendar.HOUR_OF_DAY, t / 60);
            trigger.set(Calendar.MINUTE, t % 60);
            if (trigger.getTimeInMillis() > nowMs + 5_000L) {
                chosenSlotMin = t;
                break;
            }
        }

        if (chosenSlotMin == -1) {
            trigger = (Calendar) now.clone();
            trigger.add(Calendar.DAY_OF_YEAR, 1);
            trigger.set(Calendar.HOUR_OF_DAY, startMin / 60);
            trigger.set(Calendar.MINUTE, startMin % 60);
            trigger.set(Calendar.SECOND, 0);
            trigger.set(Calendar.MILLISECOND, 0);
            chosenSlotMin = startMin;
        }

        Intent intent = new Intent(context, WaterReminderReceiver.class);
        intent.setAction(ACTION_WATER_REMINDER);
        intent.putExtra(EXTRA_SLOT_LABEL, formatTime12(chosenSlotMin));

        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        scheduleReliableWakeup(context, trigger.getTimeInMillis(), pendingIntent);
    }

    public static void scheduleTestInSeconds(Context context, int seconds) {
        ensureChannel(context);
        long triggerAtMs = System.currentTimeMillis() + (Math.max(2, seconds) * 1000L);
        Intent intent = new Intent(context, WaterReminderReceiver.class);
        intent.setAction(ACTION_TEST_DELAYED);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                TEST_ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        scheduleReliableWakeup(context, triggerAtMs, pendingIntent);
    }

    private static void scheduleReliableWakeup(Context context, long triggerAtMs, PendingIntent pendingIntent) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Intent showIntent = new Intent(context, MainActivity.class);
        showIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent showPending = PendingIntent.getActivity(
                context,
                4001,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        // setAlarmClock() wakes the device reliably through Doze mode and OEM battery savers
        try {
            AlarmManager.AlarmClockInfo info = new AlarmManager.AlarmClockInfo(triggerAtMs, showPending);
            alarmManager.setAlarmClock(info, pendingIntent);
            return;
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }

        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent);
        } catch (SecurityException se) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent);
        }
    }
}
