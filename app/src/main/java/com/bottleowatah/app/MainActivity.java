package com.bottleowatah.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.util.Locale;

public class MainActivity extends Activity implements SensorEventListener {
    private static final int REQ_NOTIFICATIONS = 101;
    private FrameLayout rootLayout;
    private WebView webView;
    private SensorManager sensorManager;
    private Sensor accelSensor;
    private float smoothX = 0f;
    private float smoothY = 0f;
    private long lastGyroEmitMs = 0L;
    private boolean webReady = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ReminderScheduler.ensureChannel(this);
        ReminderScheduler.scheduleNextReminder(this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
            }
        }

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        }

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#10243D"));
        rootLayout.setFitsSystemWindows(true);

        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            int left = 0, top = 0, right = 0, bottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });

        applySystemBarAppearance("#10243D", "#0B1A2E", false);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#10243D"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                webReady = true;
            }
        });
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.loadUrl("file:///android_asset/index.html");

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        rootLayout.addView(webView, params);
        setContentView(rootLayout);
        rootLayout.requestApplyInsets();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sensorManager != null && accelSensor != null) {
            sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME);
        }
        if (webReady && webView != null) {
            webView.evaluateJavascript("if(window.syncPendingLogs) window.syncPendingLogs();", null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!webReady || webView == null || event == null || event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastGyroEmitMs < 33L) return; // ~30 fps smooth low-power parallax
        lastGyroEmitMs = now;

        // Normalize gentle phone tilt to [-1, 1]
        float rawX = Math.max(-1f, Math.min(1f, -event.values[0] / 6.0f));
        float rawY = Math.max(-1f, Math.min(1f, (event.values[1] - 4.5f) / 6.0f));

        // Low-pass filter for buttery slow parallax motion
        smoothX = smoothX + (rawX - smoothX) * 0.14f;
        smoothY = smoothY + (rawY - smoothY) * 0.14f;

        final String js = String.format(Locale.US, "if(window.onGyroTilt) window.onGyroTilt(%.3f, %.3f);", smoothX, smoothY);
        webView.post(() -> webView.evaluateJavascript(js, null));
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void applySystemBarAppearance(String statusHex, String navHex, boolean lightStatusIcons) {
        Window window = getWindow();
        if (window == null) return;
        try {
            int statusColor = Color.parseColor(statusHex);
            int navColor = Color.parseColor(navHex);
            if (rootLayout != null) {
                rootLayout.setBackgroundColor(statusColor);
            }
            if (webView != null) {
                webView.setBackgroundColor(navColor);
            }
            window.setStatusBarColor(statusColor);
            window.setNavigationBarColor(navColor);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    controller.setSystemBarsAppearance(lightStatusIcons ? mask : 0, mask);
                }
            } else {
                int flags = window.getDecorView().getSystemUiVisibility();
                if (lightStatusIcons) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                } else {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                window.getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    private class AndroidBridge {
        @JavascriptInterface
        public void updateSchedule(String startHHMM, String endHHMM, int intervalMin, int glassMl, boolean enabled) {
            ReminderScheduler.saveConfig(MainActivity.this, startHHMM, endHHMM, intervalMin, glassMl, enabled);
            ReminderScheduler.scheduleNextReminder(MainActivity.this);
        }

        @JavascriptInterface
        public void updateWidgetData(int intakeMl, int goalMl, String nextLabel, int glassMl) {
            WaterWidgetProvider.saveWidgetState(MainActivity.this, intakeMl, goalMl, nextLabel, glassMl);
        }

        @JavascriptInterface
        public void setSystemBarColor(String statusHex, String navHex, boolean lightStatusIcons) {
            runOnUiThread(() -> applySystemBarAppearance(statusHex, navHex, lightStatusIcons));
        }

        @JavascriptInterface
        public void testNotification() {
            WaterReminderReceiver.showNotification(MainActivity.this, null, true);
        }

        @JavascriptInterface
        public void testNotificationDelayed(int seconds) {
            ReminderScheduler.scheduleTestInSeconds(MainActivity.this, seconds);
        }

        @JavascriptInterface
        public int consumePendingNotifLogs() {
            SharedPreferences prefs = getSharedPreferences(ReminderScheduler.PREFS_NAME, Context.MODE_PRIVATE);
            int count = prefs.getInt("pending_notif_logs", 0);
            if (count > 0) {
                prefs.edit().putInt("pending_notif_logs", 0).apply();
            }
            return count;
        }

        @JavascriptInterface
        public boolean isBatteryOptimizationIgnored() {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        }

        @JavascriptInterface
        public void openBatterySettings() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void openNotificationSettings() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                    startActivity(intent);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void openExactAlarmSettings() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runOnUiThread(() -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Exception ignored) {}
                });
            }
        }

        @JavascriptInterface
        public boolean canScheduleExactAlarms() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
                return am != null && am.canScheduleExactAlarms();
            }
            return true;
        }

        @JavascriptInterface
        public boolean hasNotificationPermission() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
            }
            return true;
        }

        @JavascriptInterface
        public void requestNotificationPermission() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runOnUiThread(() -> {
                    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
                    } else {
                        WaterReminderReceiver.showNotification(MainActivity.this, null, true);
                    }
                });
            } else {
                WaterReminderReceiver.showNotification(MainActivity.this, null, true);
            }
        }
    }
}
