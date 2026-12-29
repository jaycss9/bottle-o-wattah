package com.bottleowatah.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.PowerManager;

public class WaterReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            ReminderScheduler.scheduleNextReminder(context);
            return;
        }

        if (ReminderScheduler.ACTION_LOG_FROM_NOTIF.equals(action)) {
            int notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIF_ID, -1);
            if (notifId != -1) {
                NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager != null) manager.cancel(notifId);
            }
            // Queue a quick pending drink so the WebView picks it up when opened
            SharedPreferences prefs = context.getSharedPreferences(ReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE);
            int pending = prefs.getInt("pending_notif_logs", 0);
            prefs.edit().putInt("pending_notif_logs", pending + 1).apply();
            return;
        }

        if (ReminderScheduler.ACTION_TEST_DELAYED.equals(action)) {
            wakeScreenBriefly(context);
            showNotification(context, null, true);
            return;
        }

        if (ReminderScheduler.ACTION_WATER_REMINDER.equals(action)) {
            wakeScreenBriefly(context);
            String slotLabel = intent.getStringExtra(ReminderScheduler.EXTRA_SLOT_LABEL);
            showNotification(context, slotLabel, false);
            ReminderScheduler.scheduleNextReminder(context);
        }
    }

    private void wakeScreenBriefly(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                @SuppressWarnings("deprecation")
                PowerManager.WakeLock wl = pm.newWakeLock(
                        PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE,
                        "bottleowatah:reminder_wake"
                );
                wl.acquire(4000L);
            }
        } catch (Exception ignored) {}
    }

    public static void showNotification(Context context, String slotLabel, boolean isTest) {
        ReminderScheduler.ensureChannel(context);

        SharedPreferences prefs = context.getSharedPreferences(ReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE);
        int glassMl = prefs.getInt(ReminderScheduler.KEY_GLASS_ML, 250);
        int notificationId = isTest ? 2002 : (int) (System.currentTimeMillis() % 100000);

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context,
                1001,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent logIntent = new Intent(context, WaterReminderReceiver.class);
        logIntent.setAction(ReminderScheduler.ACTION_LOG_FROM_NOTIF);
        logIntent.putExtra(ReminderScheduler.EXTRA_NOTIF_ID, notificationId);
        PendingIntent logPending = PendingIntent.getBroadcast(
                context,
                notificationId + 1,
                logIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String title = isTest
                ? "Bottle’o’watah lock-screen alert"
                : (slotLabel != null ? "Time to drink water · " + slotLabel : "Time to drink water");
        String body = "Take a refreshing sip (" + glassMl + " ml suggested) to stay hydrated.";

        Notification.Action logAction = new Notification.Action.Builder(
                null,
                "Drank " + glassMl + " ml",
                logPending
        ).build();

        Notification.Builder builder = new Notification.Builder(context, ReminderScheduler.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_water_drop)
                .setColor(Color.parseColor("#0EA5E9"))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_MAX)
                .setDefaults(Notification.DEFAULT_ALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(contentIntent)
                .setFullScreenIntent(contentIntent, true)
                .addAction(logAction);

        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            try {
                manager.notify(notificationId, builder.build());
            } catch (SecurityException ignored) {
            }
        }
    }
}
