package com.aquapulse.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.Locale;

public class WaterWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_WIDGET_ADD = "com.aquapulse.app.ACTION_WIDGET_ADD";
    public static final String KEY_WIDGET_INTAKE = "widget_intake_ml";
    public static final String KEY_WIDGET_GOAL = "widget_goal_ml";
    public static final String KEY_WIDGET_NEXT = "widget_next_label";
    public static final String KEY_WIDGET_DATE = "widget_date_key";

    private static String todayKey() {
        Calendar c = Calendar.getInstance();
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        updateAllWidgets(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_WIDGET_ADD.equals(intent.getAction())) {
            SharedPreferences prefs = context.getSharedPreferences(ReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE);
            String tk = todayKey();
            int currentIntake = tk.equals(prefs.getString(KEY_WIDGET_DATE, ""))
                    ? prefs.getInt(KEY_WIDGET_INTAKE, 0) : 0;
            int glassMl = Math.max(50, prefs.getInt(ReminderScheduler.KEY_GLASS_ML, 250));
            int pendingLogs = prefs.getInt("pending_notif_logs", 0);

            prefs.edit()
                    .putString(KEY_WIDGET_DATE, tk)
                    .putInt(KEY_WIDGET_INTAKE, currentIntake + glassMl)
                    .putInt("pending_notif_logs", pendingLogs + 1)
                    .apply();

            updateAllWidgets(context);
        }
    }

    public static void saveWidgetState(Context context, int intakeMl, int goalMl, String nextLabel, int glassMl) {
        SharedPreferences prefs = context.getSharedPreferences(ReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_WIDGET_DATE, todayKey())
                .putInt(KEY_WIDGET_INTAKE, Math.max(0, intakeMl))
                .putInt(KEY_WIDGET_GOAL, Math.max(100, goalMl))
                .putString(KEY_WIDGET_NEXT, nextLabel != null ? nextLabel : "")
                .putInt(ReminderScheduler.KEY_GLASS_ML, Math.max(50, glassMl))
                .apply();
        updateAllWidgets(context);
    }

    public static void updateAllWidgets(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, WaterWidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(component);
        if (ids == null || ids.length == 0) return;

        SharedPreferences prefs = context.getSharedPreferences(ReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE);
        String tk = todayKey();
        int intake = tk.equals(prefs.getString(KEY_WIDGET_DATE, ""))
                ? prefs.getInt(KEY_WIDGET_INTAKE, 0) : 0;
        int goal = Math.max(100, prefs.getInt(KEY_WIDGET_GOAL, 2500));
        int glassMl = Math.max(50, prefs.getInt(ReminderScheduler.KEY_GLASS_ML, 250));
        int pct = Math.min(100, Math.round((intake * 100f) / goal));
        String nextLabel = prefs.getString(KEY_WIDGET_NEXT, "10:00 AM");
        if (nextLabel == null || nextLabel.isEmpty()) nextLabel = "10:00 AM";

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                context,
                5001,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent addIntent = new Intent(context, WaterWidgetProvider.class);
        addIntent.setAction(ACTION_WIDGET_ADD);
        PendingIntent addPending = PendingIntent.getBroadcast(
                context,
                5002,
                addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String intakeText = String.format(Locale.US, "%,d / %,d ml", intake, goal);
        String pctText = pct + "%";
        String nextText = "Next · " + nextLabel;
        String btnText = "+" + glassMl + " ml";

        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_water);
            views.setTextViewText(R.id.widget_intake, intakeText);
            views.setTextViewText(R.id.widget_pct, pctText);
            views.setTextViewText(R.id.widget_next, nextText);
            views.setTextViewText(R.id.widget_add_btn, btnText);
            views.setProgressBar(R.id.widget_progress, 100, pct, false);
            views.setOnClickPendingIntent(R.id.widget_root, openPending);
            views.setOnClickPendingIntent(R.id.widget_add_btn, addPending);
            manager.updateAppWidget(id, views);
        }
    }
}
