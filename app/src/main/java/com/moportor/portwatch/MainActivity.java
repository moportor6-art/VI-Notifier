package com.moportor.portwatch;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Notifier.createChannels(this);
        CheckWorker.schedule(this, false);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web = new WebView(this);
        web.setBackgroundColor(0xFF0D0A14);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "PW");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !"appassets.androidplatform.net".equals(r.getUrl().getHost());
            }
        });
        setContentView(web);
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");

        if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(this)
                && !Tracker.prefs(this).getBoolean("askedPerm", false)) {
            Tracker.prefs(this).edit().putBoolean("askedPerm", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (web != null) web.evaluateJavascript("window.onSettingsChanged && onSettingsChanged()", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        BubbleManager.get(this).dismiss(); // ya estás viendo la app
        if (web != null) web.evaluateJavascript("window.onResumeApp && onResumeApp()", null);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? goBack() : false", value -> {
            if (!"true".equals(value)) MainActivity.super.onBackPressed();
        });
    }

    class Bridge {
        @JavascriptInterface
        public String getCache() { return Tracker.readCache(MainActivity.this); }

        /** La interfaz ya mostró estos datos: se guardan y se actualiza la instantánea sin avisar. */
        @JavascriptInterface
        public void ingest(String json) {
            Tracker.saveCache(MainActivity.this, json);
            try { Tracker.diff(MainActivity.this, json); } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String getSettings() {
            try {
                return Tracker.settingsJson(MainActivity.this).put("notifAllowed", Notifier.allowed(MainActivity.this))
                        .put("bubbleAllowed", BubbleManager.canShow(MainActivity.this)).toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface
        public void setToggle(String key, boolean value) {
            Tracker.prefs(MainActivity.this).edit().putBoolean(key, value).apply();
        }

        @JavascriptInterface
        public void setInterval(int minutes) {
            Tracker.prefs(MainActivity.this).edit().putInt(Tracker.P_INTERVAL, Math.max(15, minutes)).apply();
            CheckWorker.schedule(MainActivity.this, true);
        }

        @JavascriptInterface
        public void setThreshold(float v) {
            Tracker.prefs(MainActivity.this).edit().putFloat(Tracker.P_THRESHOLD, v).apply();
        }

        @JavascriptInterface
        public void enableNotifications() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED
                        && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    return;
                }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED
                        && !Tracker.prefs(MainActivity.this).getBoolean("askedPerm2", false)) {
                    Tracker.prefs(MainActivity.this).edit().putBoolean("askedPerm2", true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    return;
                }
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                startActivity(i);
            });
        }

        @JavascriptInterface
        public void enableBubbles() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()))));
        }

        @JavascriptInterface
        public void testBubble() {
            if (!BubbleManager.canShow(MainActivity.this)) { enableBubbles(); return; }
            List<Tracker.Alert> a = new ArrayList<>();
            a.add(new Tracker.Alert("lider", "🏆 Prueba de burbuja",
                    "Arrástrala, suéltala en la ✕ para cerrarla o tócala para abrir la app."));
            runOnUiThread(() -> {
                moveTaskToBack(true); // sal al inicio para verla flotando
                BubbleManager.get(MainActivity.this).show(a);
            });
        }

        @JavascriptInterface
        public void testNotification() {
            List<Tracker.Alert> a = new ArrayList<>();
            a.add(new Tracker.Alert("lider", "🏆 Prueba de PortWatch VI",
                    "Así te llegarán los avisos cuando cambie el avance."));
            Notifier.post(MainActivity.this, a);
        }

        @JavascriptInterface
        public void openUrl(String url) {
            if (url == null || !url.startsWith("https://")) return;
            runOnUiThread(() -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))));
        }

        @JavascriptInterface
        public String version() { return "0.2"; }
    }
}
