package com.lyricbridge.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Настройки приложения: исключённые пакеты, провайдеры, закреплённые тексты. */
public final class Store {

    private static final String PREFS = "cfg";

    public static final class Provider {
        public String id;
        public String name;
        public String type;      // "lrclib" | "http"
        public String url;       // шаблон для http
        public boolean enabled;

        public Provider(String id, String name, String type, String url, boolean enabled) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.url = url;
            this.enabled = enabled;
        }
    }

    /** Закреплённый пользователем текст и источник, из которого он выбран. */
    public static final class Pin {
        public String key;
        public String artist;
        public String title;
        public String source;   // "lrclib" | "local" | "" для старых записей
        public String lyric;
        public long savedAt;
    }

    public static final String SOURCE_LRCLIB = "lrclib";
    public static final String SOURCE_LOCAL = "local";

    private Store() {
    }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Язык берём из системы, без ручного переключателя. */
    public static boolean isRussian(Context c) {
        return c.getResources().getConfiguration().getLocales().get(0)
                .getLanguage().startsWith("ru");
    }

    // ---- исключённые приложения ----

    public static Set<String> excluded(Context c) {
        Set<String> out = new LinkedHashSet<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("excluded", "[]"));
            for (int i = 0; i < a.length(); i++) {
                out.add(a.getString(i));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void setExcluded(Context c, Set<String> set) {
        JSONArray a = new JSONArray();
        for (String s : set) {
            a.put(s);
        }
        p(c).edit().putString("excluded", a.toString()).apply();
    }

    // ---- провайдеры ----

    public static List<Provider> providers(Context c) {
        List<Provider> out = new ArrayList<>();
        String raw = p(c).getString("providers", null);
        if (raw == null) {
            out.add(defaultProvider());
            return out;
        }
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                try {
                    JSONObject o = a.getJSONObject(i);
                    out.add(new Provider(
                            o.optString("id"),
                            o.optString("name"),
                            o.optString("type", "http"),
                            o.optString("url"),
                            o.optBoolean("enabled", true)));
                } catch (Throwable ignored) {
                    // Один повреждённый элемент не должен обнулять весь список.
                }
            }
        } catch (Throwable ignored) {
            out.add(defaultProvider());
        }
        return out;
    }

    private static Provider defaultProvider() {
        return new Provider("lrclib", "lrclib.net", "lrclib", "", true);
    }

    public static void setProviders(Context c, List<Provider> list) {
        JSONArray a = new JSONArray();
        for (Provider pr : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", pr.id);
                o.put("name", pr.name);
                o.put("type", pr.type);
                o.put("url", pr.url);
                o.put("enabled", pr.enabled);
            } catch (Throwable ignored) {
            }
            a.put(o);
        }
        p(c).edit().putString("providers", a.toString()).apply();
    }

    // ---- недавно замеченные приложения ----

    public static List<String> recent(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) {
                out.add(a.getString(i));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static synchronized void markRecent(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        List<String> list = recent(c);
        list.remove(pkg);
        list.add(0, pkg);
        while (list.size() > 8) {
            list.remove(list.size() - 1);
        }
        JSONArray a = new JSONArray();
        for (String s : list) {
            a.put(s);
        }
        p(c).edit().putString("recent", a.toString()).apply();
    }

    // ---- закреплённые тексты (выбор пользователя или локальный файл) ----

    /** Ключ трека без длительности: работает в любом плеере. */
    public static String trackKey(String artist, String title) {
        return (artist == null ? "" : artist).trim().toLowerCase(Locale.ROOT)
                + "\u0000" + (title == null ? "" : title).trim().toLowerCase(Locale.ROOT);
    }

    private static AtomicFile assignFile(Context c) {
        return new AtomicFile(new java.io.File(c.getFilesDir(), "assignments.json"));
    }

    private static synchronized JSONObject assignAll(Context c) {
        AtomicFile f = assignFile(c);
        if (!f.getBaseFile().exists() && !new java.io.File(f.getBaseFile().getPath() + ".bak").exists()) {
            return new JSONObject();
        }
        java.io.FileInputStream in = null;
        try {
            in = f.openRead();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new JSONObject(new String(bos.toByteArray(), "UTF-8"));
        } catch (Throwable ignored) {
            return new JSONObject();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static synchronized boolean assignSave(Context c, JSONObject o) {
        java.io.FileOutputStream out = null;
        try {
            AtomicFile f = assignFile(c);
            out = f.startWrite();
            out.write(o.toString().getBytes("UTF-8"));
            f.finishWrite(out);
            return true;
        } catch (Throwable t) {
            if (out != null) {
                try {
                    assignFile(c).failWrite(out);
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
    }

    public static String assigned(Context c, String artist, String title) {
        try {
            JSONObject all = assignAll(c);
            Object v = all.opt(trackKey(artist, title));
            String lyric = null;
            if (v instanceof String) {
                lyric = (String) v;
            } else if (v instanceof JSONObject) {
                lyric = ((JSONObject) v).optString("lyric", "");
            }
            return lyric == null || lyric.isEmpty() ? null : lyric;
        } catch (Throwable t) {
            return null;
        }
    }

    public static synchronized boolean assign(Context c, String artist, String title, String lrc) {
        return assign(c, artist, title, lrc, "");
    }

    public static synchronized boolean assign(Context c, String artist, String title, String lrc,
                                               String source) {
        JSONObject all = assignAll(c);
        try {
            JSONObject rec = new JSONObject();
            rec.put("lyric", lrc);
            rec.put("artist", artist == null ? "" : artist.trim());
            rec.put("title", title == null ? "" : title.trim());
            rec.put("source", source == null ? "" : source);
            rec.put("savedAt", System.currentTimeMillis());
            all.put(trackKey(artist, title), rec);
        } catch (Throwable t) {
            return false;
        }
        return assignSave(c, all);
    }

    public static synchronized boolean unassign(Context c, String artist, String title) {
        return unassignKey(c, trackKey(artist, title));
    }

    /** Удаляет закрепление по точному ключу из списка {@link #pins(Context)}. */
    public static synchronized boolean unassignKey(Context c, String key) {
        JSONObject all = assignAll(c);
        all.remove(key);
        return assignSave(c, all);
    }

    /** Все закрепления для списка в настройках; старый строковый формат тоже читается. */
    public static synchronized List<Pin> pins(Context c) {
        List<Pin> out = new ArrayList<>();
        try {
            JSONObject all = assignAll(c);
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String key = it.next();
                Object raw = all.opt(key);
                Pin p = new Pin();
                p.key = key;
                p.lyric = "";
                p.artist = "";
                p.title = "";
                p.source = "";
                if (raw instanceof JSONObject) {
                    JSONObject o = (JSONObject) raw;
                    p.lyric = optStr(o, "lyric");
                    p.artist = optStr(o, "artist");
                    p.title = optStr(o, "title");
                    p.source = optStr(o, "source");
                    p.savedAt = o.optLong("savedAt", 0L);
                } else if (raw instanceof String) {
                    p.lyric = (String) raw;
                    p.source = "";
                    p.savedAt = 0L;
                } else {
                    continue;
                }
                if (p.lyric == null || p.lyric.trim().isEmpty()) {
                    continue;
                }
                if (p.artist.isEmpty() || p.title.isEmpty()) {
                    int z = key.indexOf('\u0000');
                    if (z >= 0) {
                        if (p.artist.isEmpty()) {
                            p.artist = key.substring(0, z);
                        }
                        if (p.title.isEmpty()) {
                            p.title = key.substring(z + 1);
                        }
                    } else if (p.title.isEmpty()) {
                        p.title = key;
                    }
                }
                out.add(p);
            }
        } catch (Throwable ignored) {
        }
        out.sort((a, b) -> {
            int byTime = Long.compare(b.savedAt, a.savedAt);
            if (byTime != 0) {
                return byTime;
            }
            int byTitle = a.title.compareToIgnoreCase(b.title);
            return byTitle != 0 ? byTitle : a.artist.compareToIgnoreCase(b.artist);
        });
        return out;
    }

    private static String optStr(JSONObject o, String name) {
        String v = o.optString(name, "");
        return v == null ? "" : v;
    }
}
