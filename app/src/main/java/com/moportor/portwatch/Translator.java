package com.moportor.portwatch;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

/** Traducción automática (Google Translate, sin clave) con caché en el teléfono. */
public final class Translator {
    public static final String P_LANG = "lang"; // "es" por defecto, "orig" = sin traducir
    private static final Map<String, JSONObject> caches = new HashMap<>();
    private static final Map<String, Boolean> dirty = new HashMap<>();

    private Translator() {}

    public static String lang(Context c) {
        return Tracker.prefs(c).getString(P_LANG, "es");
    }

    private static File file(Context c, String lang) {
        return new File(c.getFilesDir(), "tr_" + lang + ".json");
    }

    private static synchronized JSONObject cache(Context c, String lang) {
        JSONObject o = caches.get(lang);
        if (o == null) {
            try {
                o = new JSONObject(new String(Files.readAllBytes(file(c, lang).toPath()), StandardCharsets.UTF_8));
            } catch (Exception e) {
                o = new JSONObject();
            }
            caches.put(lang, o);
        }
        return o;
    }

    static String key(String text) {
        return Integer.toHexString(text.hashCode()) + ":" + text.length();
    }

    public static synchronized String cached(Context c, String text, String lang) {
        return cache(c, lang).optString(key(text), null);
    }

    /** Traduce (bloquea: llamar fuera del hilo principal). Si falla, devuelve el original. */
    public static String translate(Context c, String text, String lang) {
        if (text == null || text.trim().isEmpty() || "orig".equals(lang)) return text;
        String hit = cached(c, text, lang);
        if (hit != null) return hit;
        try {
            StringBuilder out = new StringBuilder();
            // Google acepta ~5000 caracteres por petición: se parte por párrafos/frases
            for (String part : split(text, 3500)) out.append(request(part, lang));
            String res = out.toString();
            synchronized (Translator.class) {
                cache(c, lang).put(key(text), res);
                dirty.put(lang, true);
            }
            return res;
        } catch (Exception e) {
            return text;
        }
    }

    private static String request(String text, String lang) throws Exception {
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t&tl="
                + URLEncoder.encode(lang, "UTF-8") + "&q=" + URLEncoder.encode(text, "UTF-8");
        JSONArray a = new JSONArray(Updater.getText(url)).getJSONArray(0);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            JSONArray seg = a.optJSONArray(i);
            if (seg != null && !seg.isNull(0)) b.append(seg.optString(0));
        }
        return b.toString();
    }

    private static java.util.List<String> split(String t, int max) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        while (t.length() > max) {
            int cut = t.lastIndexOf(". ", max);
            if (cut < max / 2) cut = t.lastIndexOf(' ', max);
            if (cut <= 0) cut = max; else cut++;
            parts.add(t.substring(0, cut));
            t = t.substring(cut);
        }
        parts.add(t);
        return parts;
    }

    /** Guarda en disco lo traducido (se llama de vez en cuando). */
    public static synchronized void flush(Context c) {
        for (Map.Entry<String, Boolean> e : dirty.entrySet()) {
            if (!e.getValue()) continue;
            JSONObject o = caches.get(e.getKey());
            if (o == null) continue;
            // Límite para no crecer sin fin: si pasa de ~3000 textos se empieza de nuevo
            if (o.length() > 3000) { o = new JSONObject(); caches.put(e.getKey(), o); }
            try (FileOutputStream f = new FileOutputStream(file(c, e.getKey()))) {
                f.write(o.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
            e.setValue(false);
        }
    }
}
