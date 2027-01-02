package com.clawton.douyintv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 本地观看历史：视频和直播统一存一份，按最近观看排序。 */
public class HistoryStore {
    private static final String PREF = "dtv_history";
    private static final String KEY = "items";
    private static final int MAX = 100;

    public static class Entry {
        public String type = "video";   // video / live
        public String id = "";
        public String title = "";
        public String author = "";
        public String cover = "";
        public long ts = 0;
        public long position = 0;       // 视频上次位置，毫秒
        public long duration = 0;
        public int liveStatus = 0;      // 直播：0=未知 2=在播 4=已关播
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static synchronized List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<Entry>();
        String raw = sp(c).getString(KEY, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Entry e = new Entry();
                e.type = o.optString("type", "video");
                e.id = o.optString("id", "");
                e.title = o.optString("title", "");
                e.author = o.optString("author", "");
                e.cover = o.optString("cover", "");
                e.ts = o.optLong("ts", 0);
                e.position = o.optLong("position", 0);
                e.duration = o.optLong("duration", 0);
                e.liveStatus = o.optInt("liveStatus", 0);
                if (e.id.length() > 0) out.add(e);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context c, List<Entry> items) {
        try {
            JSONArray arr = new JSONArray();
            int n = Math.min(items.size(), MAX);
            for (int i = 0; i < n; i++) {
                Entry e = items.get(i);
                JSONObject o = new JSONObject();
                o.put("type", e.type);
                o.put("id", e.id);
                o.put("title", e.title);
                o.put("author", e.author);
                o.put("cover", e.cover);
                o.put("ts", e.ts);
                o.put("position", e.position);
                o.put("duration", e.duration);
                o.put("liveStatus", e.liveStatus);
                arr.put(o);
            }
            sp(c).edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static synchronized void addVideo(Context c, String id, String title, String author,
                                             String cover, long position, long duration) {
        if (id == null || id.length() == 0) return;
        List<Entry> items = list(c);
        removeFrom(items, "video", id);
        Entry e = new Entry();
        e.type = "video";
        e.id = id;
        e.title = safe(title);
        e.author = safe(author);
        e.cover = safe(cover);
        e.ts = System.currentTimeMillis();
        e.duration = Math.max(0, duration);
        e.position = normalizePos(position, e.duration);
        items.add(0, e);
        if (items.size() > MAX) items = new ArrayList<Entry>(items.subList(0, MAX));
        save(c, items);
    }

    public static synchronized void updateVideoProgress(Context c, String id, long position, long duration) {
        if (id == null || id.length() == 0) return;
        List<Entry> items = list(c);
        for (int i = 0; i < items.size(); i++) {
            Entry e = items.get(i);
            if ("video".equals(e.type) && id.equals(e.id)) {
                e.position = normalizePos(position, duration);
                if (duration > 0) e.duration = duration;
                e.ts = System.currentTimeMillis();
                if (i > 0) {
                    items.remove(i);
                    items.add(0, e);
                }
                save(c, items);
                return;
            }
        }
    }

    public static synchronized void addLive(Context c, String rid, String nick, String title, String cover) {
        if (rid == null || rid.length() == 0) return;
        List<Entry> items = list(c);
        removeFrom(items, "live", rid);
        Entry e = new Entry();
        e.type = "live";
        e.id = rid;
        e.author = safe(nick);
        e.title = safe(title).length() > 0 ? title : e.author;
        e.cover = safe(cover);
        e.liveStatus = 2;
        e.ts = System.currentTimeMillis();
        items.add(0, e);
        if (items.size() > MAX) items = new ArrayList<Entry>(items.subList(0, MAX));
        save(c, items);
    }

    /** 直播条目：记录最后一次确认的在播状态（2=在播，4=已结束/未开播）。 */
    public static synchronized void updateLiveState(Context c, String rid, int status) {
        if (rid == null || rid.length() == 0) return;
        List<Entry> items = list(c);
        for (int i = 0; i < items.size(); i++) {
            Entry e = items.get(i);
            if ("live".equals(e.type) && rid.equals(e.id)) {
                if (e.liveStatus != status) {
                    e.liveStatus = status;
                    save(c, items);
                }
                return;
            }
        }
    }

    /**
     * 回填旧条目的封面：早期版本存历史时漏了 cover（见 8.33.48 修队列丢封面），
     * 从 feed 缓存（files/feed_cache.json，id→cover）按 awemeId 补齐。
     */
    public static synchronized void fillMissingCovers(Context c) {
        try {
            java.io.File f = new java.io.File(c.getFilesDir(), "feed_cache.json");
            if (!f.exists() || f.length() < 10) return;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            String raw = sb.toString();
            org.json.JSONArray arr = null;
            if (raw.startsWith("{")) {
                arr = new org.json.JSONObject(raw).optJSONArray("items");
            } else {
                arr = new org.json.JSONArray(raw);
            }
            if (arr == null) return;
            java.util.HashMap<String, String> map = new java.util.HashMap<String, String>();
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id");
                String cv = o.optString("cover");
                if (id.length() > 0 && cv.length() > 0) map.put(id, cv);
            }
            if (map.isEmpty()) return;
            java.util.List<Entry> items = list(c);
            boolean changed = false;
            for (int i = 0; i < items.size(); i++) {
                Entry e = items.get(i);
                if ("video".equals(e.type) && (e.cover == null || e.cover.length() == 0)) {
                    String cv = map.get(e.id);
                    if (cv != null && cv.length() > 0) {
                        e.cover = cv;
                        changed = true;
                    }
                }
            }
            if (changed) save(c, items);
        } catch (Exception ignored) {
        }
    }

    private static long normalizePos(long pos, long duration) {
        if (pos < 0) pos = 0;
        if (duration > 0 && pos >= duration - 3000) return 0; // 快看完的从头再来
        return pos;
    }

    private static void removeFrom(List<Entry> items, String type, String id) {
        for (int i = items.size() - 1; i >= 0; i--) {
            Entry e = items.get(i);
            if (type.equals(e.type) && id.equals(e.id)) items.remove(i);
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
