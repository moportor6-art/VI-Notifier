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
    static volatile boolean visible;
    private WebView web;
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Notifier.createChannels(this);
        CheckWorker.schedule(this, false);

        final WebViewAssetLoader.AssetsPathHandler assets = new WebViewAssetLoader.AssetsPathHandler(this);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", path -> {
                    // Interfaz actualizada por el actualizador (sin reinstalar el APK)
                    java.io.File ui = "index.html".equals(path) ? Updater.uiOverride(this) : null;
                    if (ui != null) {
                        try {
                            return new WebResourceResponse("text/html", "UTF-8", new java.io.FileInputStream(ui));
                        } catch (Exception ignored) {}
                    }
                    return assets.handle(path);
                })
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
        visible = true;
        BubbleManager.get(this).dismiss(); // ya estás viendo la app
        if (web != null) web.evaluateJavascript("window.onResumeApp && onResumeApp()", null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        Translator.flush(this);
    }

    private void js(String code) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); });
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
        public String version() { return BuildConfig.VERSION_NAME; }

        // ---------- traductor ----------

        @JavascriptInterface
        public String getLang() { return Translator.lang(MainActivity.this); }

        @JavascriptInterface
        public void setLang(String lang) {
            Tracker.prefs(MainActivity.this).edit().putString(Translator.P_LANG, lang).apply();
        }

        /** Lo que ya está traducido en el teléfono, para pintarlo al instante. */
        @JavascriptInterface
        public String cached(String text, String lang) {
            String r = Translator.cached(MainActivity.this, text, lang);
            return r == null ? "" : r;
        }

        /** Traduce en segundo plano y responde a window.onTranslated(id, texto). */
        @JavascriptInterface
        public void translate(final String id, final String text, final String lang) {
            pool.execute(() -> {
                String r = Translator.translate(MainActivity.this, text, lang);
                js("window.onTranslated && onTranslated(" + org.json.JSONObject.quote(id) + ","
                        + org.json.JSONObject.quote(r == null ? "" : r) + ")");
            });
        }

        // ---------- actualizador ----------

        @JavascriptInterface
        public String updateStatus() { return Updater.status(MainActivity.this, null).toString(); }

        @JavascriptInterface
        public void checkUpdate(final boolean autoInstall) {
            pool.execute(() -> {
                org.json.JSONObject st = Updater.check(MainActivity.this, autoInstall);
                js("window.onUpdate && onUpdate(" + st + ")");
            });
        }

        @JavascriptInterface
        public void installUpdate() {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()))));
                return;
            }
            pool.execute(() -> Updater.install(MainActivity.this));
        }

        @JavascriptInterface
        public String whatsNew() { return Updater.whatsNew(MainActivity.this).toString(); }

        @JavascriptInterface
        public void reloadUi() { runOnUiThread(() -> web.reload()); }
    }
}
