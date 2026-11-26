package com.moportor.portwatch;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Descarga tracker.json de PortWatch VI, calcula puntuaciones y detecta cambios. */
public final class Tracker {
    public static final String DATA_URL =
            "https://raw.githubusercontent.com/4lwayz/portwatch-vi/main/data/tracker.json";
    public static final String PREFS = "portwatch";
    private static final String CACHE_FILE = "tracker.json";

    // Claves de preferencias (también las usa la interfaz)
    public static final String P_LEADER = "n_leader";
    public static final String P_MILESTONE = "n_milestone";
    public static final String P_SCORE = "n_score";
    public static final String P_NEWS = "n_news";
    public static final String P_LOG = "n_log";
    public static final String P_EXE = "n_exe";
    public static final String P_DMCA = "n_dmca";
    public static final String P_STABLE = "n_stable";
    public static final String P_CANDIDATES = "n_candidates";
    public static final String P_BUBBLE = "n_bubble";
    public static final String P_BAR = "n_bar";
    public static final String P_INTERVAL = "interval";
    public static final String P_THRESHOLD = "threshold";

    private Tracker() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean on(Context c, String key) {
        boolean def = !P_LOG.equals(key); // el registro detallado va apagado por defecto
        return prefs(c).getBoolean(key, def);
    }

    // ---------- red y caché ----------

    public static String download() throws Exception {
        URL url = new URL(DATA_URL + "?t=" + (System.currentTimeMillis() / 60000));
        HttpURLConnection con = (HttpURLConnection) url.openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setRequestProperty("User-Agent", "PortWatchVI-Android/0.2");
        try {
            int code = con.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            con.disconnect();
        }
    }

    public static void saveCache(Context c, String json) {
        try (FileOutputStream f = new FileOutputStream(new File(c.getFilesDir(), CACHE_FILE))) {
            f.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    public static String readCache(Context c) {
        File file = new File(c.getFilesDir(), CACHE_FILE);
        if (!file.exists()) return "";
        try (FileInputStream f = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = f.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- puntuación (misma escala que el sitio: 0-100) ----------

    static final String[] LADDER = {"loads", "boots", "menu", "world", "playable"};
    static final double[] TICK = {10, 20, 30, 40, 50};

    static double clamp01(double v) {
        if (Double.isNaN(v)) return 0;
        return Math.max(0, Math.min(1, v));
    }

    static double ladder(JSONObject gta, String key) {
        Object v = gta.opt(key);
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        if (v instanceof Number) return clamp01(((Number) v).doubleValue());
        return 0;
    }

    static double stabilityValue(Object v) {
        if (v instanceof Number) return clamp01(((Number) v).doubleValue());
        if (!(v instanceof String)) return 0;
        switch ((String) v) {
            case "often": return 0.25;
            case "sometimes": return 0.55;
            case "rarely": return 0.8;
            case "stable": return 1;
            default: return 0;
        }
    }

    public static final class Score {
        public double score;
        public String reached = "groundwork";
        public int rank; // posición en el ladder (0 = groundwork … 6 = complete)
        public double stability, fps;
        /** Jugable, casi sin crasheos y a 30 FPS o más (o el juego completo): lo que se considera "estable". */
        public boolean stable() { return rank >= 6 || (rank >= 5 && stability >= 0.8 && fps >= 30); }
    }

    public static Score score(JSONObject effort) {
        Score s = new Score();
        JSONObject gw = effort.optJSONObject("groundwork");
        double g = 0;
        if (gw != null) {
            g = 0.2 * clamp01(gw.optDouble("loader", 0)) + 0.28 * clamp01(gw.optDouble("shaders", 0))
                    + 0.32 * clamp01(gw.optDouble("graphics", 0)) + 0.2 * clamp01(gw.optDouble("proven", 0));
        }
        JSONObject gta = effort.optJSONObject("gta");
        if (gta == null) gta = new JSONObject();
        double score = 10 * g, prev = score;
        for (int i = 0; i < LADDER.length; i++) {
            double v = ladder(gta, LADDER[i]);
            if (v >= 1) {
                score = TICK[i];
                prev = score;
                s.reached = LADDER[i];
                s.rank = i + 1;
                continue;
            }
            if (v > 0) score = Math.max(score, prev + v * (TICK[i] - prev));
            break;
        }
        s.stability = stabilityValue(gta.opt("stability"));
        s.fps = gta.optDouble("fps", 0);
        if ("playable".equals(s.reached)) {
            double q = 0.35 * clamp01(gta.optDouble("story", 0))
                    + 0.25 * clamp01(gta.optDouble("render", 0))
                    + 0.2 * clamp01(gta.optDouble("fps", 0) / 30.0)
                    + 0.2 * stabilityValue(gta.opt("stability"));
            score = 50 + q * 50;
            if (q >= 1) { s.reached = "complete"; s.rank = 6; }
        }
        if (effort.has("manualScore") && !effort.isNull("manualScore")) {
            double m = effort.optDouble("manualScore", Double.NaN);
            if (!Double.isNaN(m)) score = Math.max(0, Math.min(100, m));
        }
        s.score = Math.round(score * 10) / 10.0;
        return s;
    }

    public static String milestoneEs(String key) {
        switch (key) {
            case "loads": return "El exe arranca";
            case "boots": return "Primer fotograma";
            case "menu": return "Menú principal";
            case "world": return "Dentro del mundo";
            case "playable": return "Jugable";
            case "complete": return "Completo";
            default: return "Trabajo base";
        }
    }

    // ---------- comparación y avisos ----------

    public static final class Alert {
        public final String channel, title, text;
        public Alert(String channel, String title, String text) {
            this.channel = channel; this.title = title; this.text = text;
        }
    }

    static String fmt(double v) {
        return String.format(Locale.US, "%.1f", v);
    }

    /** Compara el JSON nuevo con la instantánea guardada. Devuelve los avisos y guarda la nueva instantánea. */
    public static List<Alert> diff(Context c, String json) throws Exception {
        JSONObject d = new JSONObject(json);
        SharedPreferences p = prefs(c);
        String oldSnap = p.getString("snapshot", "");
        JSONObject old = oldSnap.isEmpty() ? null : new JSONObject(oldSnap);
        double threshold = p.getFloat(P_THRESHOLD, 1.0f);

        JSONObject snap = new JSONObject();
        JSONObject effSnap = new JSONObject();
        List<Alert> out = new ArrayList<>();

        // Esfuerzos en la carrera
        JSONArray efforts = d.optJSONArray("efforts");
        String leaderId = null, leaderName = null;
        double leaderScore = -1;
        int leaderStars = -1;
        if (efforts != null) {
            for (int i = 0; i < efforts.length(); i++) {
                JSONObject e = efforts.optJSONObject(i);
                if (e == null || !"tracked".equals(e.optString("tier"))) continue;
                Score s = score(e);
                String id = e.optString("id");
                String name = e.optString("name", id);
                int stars = e.optJSONObject("stats") != null ? e.optJSONObject("stats").optInt("stars", 0) : 0;
                if (s.score > leaderScore || (s.score == leaderScore && stars > leaderStars)) {
                    leaderScore = s.score; leaderId = id; leaderName = name; leaderStars = stars;
                }
                JSONObject es = new JSONObject();
                es.put("score", s.score);
                es.put("rank", s.rank);
                es.put("stable", s.stable());
                es.put("fps", e.optJSONObject("gta") != null ? e.optJSONObject("gta").optDouble("fps", 0) : 0);
                effSnap.put(id, es);

                JSONObject prev = old != null && old.optJSONObject("efforts") != null
                        ? old.optJSONObject("efforts").optJSONObject(id) : null;
                if (old == null) continue;
                if (prev == null) {
                    if (on(c, P_SCORE))
                        out.add(new Alert("progreso", "Nuevo proyecto en la carrera",
                                name + " entra con " + fmt(s.score) + "% (" + milestoneEs(s.reached) + ")"));
                    continue;
                }
                if (s.stable() && !prev.optBoolean("stable") && on(c, P_STABLE)) {
                    JSONObject g = e.optJSONObject("gta");
                    double fps = g != null ? g.optDouble("fps", 0) : 0;
                    out.add(new Alert("estable", "🚨 ¡Versión estable de GTA VI en PC: " + name + "!",
                            name + " ya es jugable, casi no crashea y va a 30 FPS o más (" + fmt(s.score) + "%"
                                    + (fps > 0 ? ", " + fmt(fps) + " FPS" : "") + ")."));
                }
                if (s.rank > prev.optInt("rank") && on(c, P_MILESTONE)) {
                    out.add(new Alert("hitos", "🎮 " + name + ": " + milestoneEs(s.reached),
                            name + " alcanzó un nuevo hito: " + milestoneEs(s.reached) + " · " + fmt(s.score) + "%"));
                } else if (Math.abs(s.score - prev.optDouble("score")) >= threshold && on(c, P_SCORE)) {
                    double delta = s.score - prev.optDouble("score");
                    out.add(new Alert("progreso", (delta > 0 ? "📈 " : "📉 ") + name + " " + fmt(s.score) + "%",
                            (delta > 0 ? "Sube " : "Baja ") + fmt(Math.abs(delta)) + " puntos (antes " + fmt(prev.optDouble("score")) + "%)"));
                }
            }
        }
        snap.put("efforts", effSnap);
        snap.put("leaderId", leaderId == null ? "" : leaderId);
        snap.put("leaderScore", leaderScore);
        if (old != null && leaderId != null && !leaderId.equals(old.optString("leaderId")) && on(c, P_LEADER)) {
            out.add(new Alert("lider", "🏆 Nuevo líder: " + leaderName,
                    leaderName + " pasa al #1 con " + fmt(leaderScore) + "%"));
        }

        // Ejecutable
        JSONObject exe = d.optJSONObject("exe");
        String exeStatus = exe != null ? exe.optString("status") : "";
        snap.put("exe", exeStatus);
        if (old != null && !exeStatus.equals(old.optString("exe")) && on(c, P_EXE)) {
            String label = "released".equals(exeStatus) ? "publicado" : "pending".equals(exeStatus) ? "en espera" : exeStatus;
            out.add(new Alert("noticias", "⏱️ Ejecutable: " + label,
                    exe != null ? exe.optString("note") : ""));
        }

        // Noticias
        JSONArray news = d.optJSONArray("news");
        JSONArray newsIds = new JSONArray();
        Set<String> oldNews = toSet(old != null ? old.optJSONArray("news") : null);
        if (news != null) {
            for (int i = 0; i < news.length(); i++) {
                JSONObject n = news.optJSONObject(i);
                if (n == null) continue;
                String id = n.optString("id");
                newsIds.put(id);
                if (old != null && !oldNews.contains(id) && on(c, P_NEWS)) {
                    out.add(new Alert("noticias", "📰 " + n.optString("title"), n.optString("dek")));
                }
            }
        }
        snap.put("news", newsIds);

        // DMCA
        JSONArray dmca = d.optJSONArray("dmca");
        JSONArray dmcaIds = new JSONArray();
        Set<String> oldDmca = toSet(old != null ? old.optJSONArray("dmca") : null);
        if (dmca != null) {
            for (int i = 0; i < dmca.length(); i++) {
                JSONObject m = dmca.optJSONObject(i);
                if (m == null) continue;
                String id = m.optString("path");
                dmcaIds.put(id);
                if (old != null && !oldDmca.contains(id) && on(c, P_DMCA)) {
                    JSONArray tr = m.optJSONArray("tracked");
                    String who = tr != null && tr.length() > 0 ? " Afecta a: " + join(tr) + "." : "";
                    out.add(new Alert("noticias", "⚠️ Nuevo aviso DMCA (" + m.optString("date") + ")",
                            m.optInt("repoCount") + " repositorio(s) retirados." + who));
                }
            }
        }
        snap.put("dmca", dmcaIds);

        // Proyectos nuevos detectados en GitHub por el explorador de PortWatch
        JSONArray cands = d.optJSONArray("candidates");
        JSONArray candIds = new JSONArray();
        Set<String> oldCand = toSet(old != null ? old.optJSONArray("candidates") : null);
        if (cands != null) {
            for (int i = 0; i < cands.length(); i++) {
                JSONObject m = cands.optJSONObject(i);
                if (m == null) continue;
                String id = m.optString("repo");
                candIds.put(id);
                if (old != null && old.has("candidates") && !oldCand.contains(id) && on(c, P_CANDIDATES)) {
                    String desc = m.optString("description", "");
                    out.add(new Alert("github", "🔎 Nuevo proyecto en GitHub: " + m.optString("name", id),
                            (desc.isEmpty() ? "" : desc + " · ") + "Sin revisar todavía por PortWatch."));
                }
            }
        }
        snap.put("candidates", candIds);

        // Registro de cambios
        JSONArray changes = d.optJSONArray("changes");
        JSONArray chIds = new JSONArray();
        Set<String> oldCh = toSet(old != null ? old.optJSONArray("changes") : null);
        int newCh = 0;
        String firstCh = null;
        if (changes != null) {
            for (int i = 0; i < changes.length(); i++) {
                JSONObject ch = changes.optJSONObject(i);
                if (ch == null) continue;
                String id = Integer.toHexString((ch.optString("date") + ch.optString("text")).hashCode());
                chIds.put(id);
                if (old != null && !oldCh.contains(id)) {
                    newCh++;
                    if (firstCh == null) firstCh = ch.optString("text");
                }
            }
        }
        snap.put("changes", chIds);
        if (newCh > 0 && on(c, P_LOG)) {
            out.add(new Alert("registro", newCh == 1 ? "Registro: 1 novedad" : "Registro: " + newCh + " novedades", firstCh));
        }

        p.edit().putString("snapshot", snap.toString())
                .putLong("lastCheck", System.currentTimeMillis())
                .putString("lastUpdated", d.optString("updated"))
                .apply();
        return out;
    }

    static Set<String> toSet(JSONArray a) {
        Set<String> s = new HashSet<>();
        if (a != null) for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
        return s;
    }

    static String join(JSONArray a) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            if (i > 0) b.append(", ");
            b.append(a.optString(i));
        }
        return b.toString();
    }

    /** Usado por la interfaz para listar las claves de ajustes. */
    public static JSONObject settingsJson(Context c) throws Exception {
        JSONObject o = new JSONObject();
        for (String k : new String[]{P_BUBBLE, P_BAR, P_STABLE, P_LEADER, P_MILESTONE, P_SCORE, P_NEWS, P_CANDIDATES, P_LOG, P_EXE, P_DMCA}) o.put(k, on(c, k));
        SharedPreferences p = prefs(c);
        o.put(P_INTERVAL, p.getInt(P_INTERVAL, 30));
        o.put(P_THRESHOLD, p.getFloat(P_THRESHOLD, 1.0f));
        o.put("lastCheck", p.getLong("lastCheck", 0));
        return o;
    }
}
