package com.moportor.portwatch;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * El actualizador de siempre:
 *  - Revisa update.json del repo VI-Notifier.
 *  - Si solo cambió la interfaz, baja solo index.html (sin reinstalar).
 *  - Si hay APK nuevo, lo baja e instala solo (Android 12+ deja actualizar sin preguntar
 *    después de la primera vez); al abrir la versión nueva muestra qué cambió.
 */
public final class Updater {
    public static final String UPDATE_URL =
            "https://raw.githubusercontent.com/moportor6-art/VI-Notifier/main/update.json";
    private static final String ACTION_INSTALL = "com.moportor.portwatch.INSTALL_RESULT";

    private Updater() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("updater", Context.MODE_PRIVATE);
    }

    public static int versionCode() { return BuildConfig.VERSION_CODE; }

    // ---------- red ----------

    static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(60000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", "VI-Notifier/" + BuildConfig.VERSION_NAME);
        int code = con.getResponseCode();
        // GitHub manda las descargas de Releases a otro dominio
        for (int i = 0; i < 5 && (code == 301 || code == 302 || code == 303 || code == 307 || code == 308); i++) {
            String loc = con.getHeaderField("Location");
            con.disconnect();
            con = (HttpURLConnection) new URL(loc).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(60000);
            code = con.getResponseCode();
        }
        if (code != 200) { con.disconnect(); throw new Exception("HTTP " + code); }
        return con;
    }

    static String getText(String url) throws Exception {
        HttpURLConnection con = open(url);
        try (InputStream in = con.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        } finally { con.disconnect(); }
    }

    static void download(String url, File dest) throws Exception {
        HttpURLConnection con = open(url);
        File tmp = new File(dest.getPath() + ".part");
        try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        } finally { con.disconnect(); }
        if (!tmp.renameTo(dest)) throw new Exception("no se pudo guardar");
    }

    // ---------- revisión ----------

    /** Revisa y baja lo necesario. Devuelve el estado para la interfaz. */
    public static synchronized JSONObject check(Context c, boolean autoInstall) {
        SharedPreferences p = prefs(c);
        JSONObject st = new JSONObject();
        try {
            JSONObject u = new JSONObject(getText(UPDATE_URL + "?t=" + System.currentTimeMillis() / 60000));
            p.edit().putString("manifest", u.toString()).putLong("checkedAt", System.currentTimeMillis()).apply();

            // 1) Solo la interfaz (lo más común): se baja index.html y listo
            JSONObject ui = u.optJSONObject("ui");
            if (ui != null && ui.optInt("version") > uiVersion(c) && ui.optInt("minVersionCode") <= versionCode()) {
                File dir = new File(c.getFilesDir(), "ui");
                dir.mkdirs();
                download(ui.getString("url") + "?t=" + System.currentTimeMillis() / 60000, new File(dir, "index.html"));
                p.edit().putInt("uiVersion", ui.optInt("version")).putBoolean("uiFresh", true).apply();
                st.put("uiUpdated", true);
            }

            // 2) APK nuevo
            int remote = u.optInt("versionCode");
            if (remote > versionCode()) {
                File apk = apkFile(c);
                if (p.getInt("apkCode", 0) != remote || !apk.exists()) {
                    download(u.getString("apk"), apk);
                    p.edit().putInt("apkCode", remote).apply();
                }
                st.put("apkReady", true);
                if (autoInstall) install(c);
            } else {
                apkFile(c).delete();
            }
        } catch (Exception e) {
            try { st.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return status(c, st);
    }

    static File apkFile(Context c) { return new File(c.getCacheDir(), "update.apk"); }

    /** Versión de la interfaz que se está usando: la del APK o una descargada más nueva. */
    public static int uiVersion(Context c) {
        return Math.max(BuildConfig.UI_VERSION, prefs(c).getInt("uiVersion", 0));
    }

    /** index.html descargado, si es más nuevo que el que trae el APK. */
    public static File uiOverride(Context c) {
        File f = new File(c.getFilesDir(), "ui/index.html");
        return f.exists() && prefs(c).getInt("uiVersion", 0) > BuildConfig.UI_VERSION ? f : null;
    }

    public static JSONObject status(Context c, JSONObject st) {
        SharedPreferences p = prefs(c);
        try {
            if (st == null) st = new JSONObject();
            st.put("versionName", BuildConfig.VERSION_NAME);
            st.put("versionCode", versionCode());
            st.put("uiVersion", uiVersion(c));
            st.put("checkedAt", p.getLong("checkedAt", 0));
            st.put("canInstall", Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls());
            st.put("installError", p.getString("installError", ""));
            String m = p.getString("manifest", "");
            if (!m.isEmpty()) {
                JSONObject u = new JSONObject(m);
                st.put("latestName", u.optString("versionName"));
                st.put("latestCode", u.optInt("versionCode"));
                st.put("apkReady", u.optInt("versionCode") > versionCode() && apkFile(c).exists());
                st.put("changes", u.optJSONArray("changes"));
            }
        } catch (Exception ignored) {}
        return st;
    }

    /** Cambios de las versiones nuevas desde la última que se abrió (una sola vez). */
    public static JSONArray whatsNew(Context c) {
        SharedPreferences p = prefs(c);
        int seen = p.getInt("seenCode", 0);
        int uiSeen = p.getInt("seenUi", 0);
        JSONArray out = new JSONArray();
        if (seen == 0) { // primera instalación: no hay nada que contar
            p.edit().putInt("seenCode", versionCode()).putInt("seenUi", uiVersion(c)).apply();
            return out;
        }
        if (seen >= versionCode() && uiSeen >= uiVersion(c)) return out;
        try {
            JSONArray ch = new JSONObject(p.getString("manifest", "{}")).optJSONArray("changes");
            if (ch != null) for (int i = 0; i < ch.length(); i++) {
                JSONObject v = ch.getJSONObject(i);
                int code = v.optInt("versionCode"), ui = v.optInt("ui");
                if ((code > seen && code <= versionCode()) || (ui > uiSeen && ui <= uiVersion(c))) out.put(v);
            }
        } catch (Exception ignored) {}
        p.edit().putInt("seenCode", versionCode()).putInt("seenUi", uiVersion(c)).apply();
        return out;
    }

    // ---------- instalación ----------

    public static void install(Context c) {
        File apk = apkFile(c);
        if (!apk.exists()) return;
        if (Build.VERSION.SDK_INT >= 26 && !c.getPackageManager().canRequestPackageInstalls()) {
            prefs(c).edit().putString("installError", "permiso").apply();
            return;
        }
        try {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(c.getPackageName());
            if (Build.VERSION.SDK_INT >= 31)
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            int id = pi.createSession(params);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (OutputStream out = s.openWrite("update.apk", 0, apk.length());
                     InputStream in = new java.io.FileInputStream(apk)) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                    s.fsync(out);
                }
                Intent i = new Intent(c, InstallReceiver.class).setAction(ACTION_INSTALL);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent pend = PendingIntent.getBroadcast(c, id, i, flags);
                s.commit(pend.getIntentSender());
            }
            prefs(c).edit().putString("installError", "").apply();
        } catch (Exception e) {
            prefs(c).edit().putString("installError", String.valueOf(e.getMessage())).apply();
        }
    }

    /** Resultado de la instalación. */
    public static class InstallReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm == null) return;
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (MainActivity.visible) {
                    c.startActivity(confirm);
                } else {
                    // En segundo plano no se puede abrir la pantalla: se avisa para tocar y actualizar
                    List<Tracker.Alert> a = new ArrayList<>();
                    a.add(new Tracker.Alert("lider", "⬇️ Actualización lista",
                            "Abre VI Notifier para instalar la versión nueva."));
                    Notifier.post(c, a);
                }
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) {
                prefs(c).edit().putString("installError", "").apply();
                return;
            }
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
                msg = "firma";
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED) msg = "cancelada";
            prefs(c).edit().putString("installError", msg == null ? "error" : msg).apply();
        }
    }
}
