package com.clawton.douyintv;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.view.ViewTreeObserver;
import android.widget.AbsListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 观看历史：视频继续从上次位置播放，直播重新取流进入直播间。 */
public class HistoryActivity extends BaseActivity {
    private static final String TAG = "DouyinTV";
    private static final String RELAY = "http://192.168.2.70:8912";
    private static final String VIDEO_PROXY = "http://192.168.2.70:8931/video?id=";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<HistoryStore.Entry> items = new ArrayList<HistoryStore.Entry>();
    private ListView list;
    private TextView emptyView;
    private HistoryAdapter adapter;
    private FocusRingView focusRing;
    private View selectedRow;
    private final RectF clipRect = new RectF();
    private final int[] locTmp = new int[2];
    private final int[] locRoot = new int[2];

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0B0F"));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(34), dp(20), dp(34), 0);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("观看历史");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 27);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("OK 继续观看   返回 退出");
        hint.setTextColor(Color.parseColor("#8D8D93"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = dp(20);
        head.addView(hint, hlp);

        col.addView(head);

        list = new ListView(this);
        list.setDivider(new ColorDrawable(0x22FFFFFF));
        list.setDividerHeight(dp(1));
        list.setSelector(new ColorDrawable(0x336FD8FF));
        list.setVerticalScrollBarEnabled(false);
        list.setPadding(0, dp(12), 0, dp(20));
        list.setClipToPadding(false);
        list.setFocusable(true);
        list.setFocusableInTouchMode(true);
        adapter = new HistoryAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < items.size()) open(items.get(pos));
            }
        });

        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        glp.topMargin = dp(10);
        col.addView(list, glp);

        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(this);
        emptyView.setText("还没有观看记录\n\n看过的视频和直播会出现在这里，方便继续观看");
        emptyView.setTextColor(Color.parseColor("#8D8D93"));
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        focusRing = new FocusRingView(this);
        root.addView(focusRing, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        list.setSelector(new ColorDrawable(0x00000000));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int state) {
                refreshRing();
            }
            public void onScroll(AbsListView v, int first, int visible, int total) {
                refreshRing();
            }
        });
        list.getViewTreeObserver().addOnGlobalLayoutListener(
            new ViewTreeObserver.OnGlobalLayoutListener() {
                public void onGlobalLayout() {
                    if (selectedRow != null) focusRing.focusOn(selectedRow, 0xFF6FD8FF, false);
                }
            });
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                selectedRow = v;
                if (v != null) focusRing.focusOn(v, 0xFF6FD8FF, true);
            }
            public void onNothingSelected(AdapterView<?> p) {
                selectedRow = null;
            }
        });
        setContentView(root);
        load(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) load(false);
    }

    private void load(boolean requestFocus) {
        items.clear();
        HistoryStore.fillMissingCovers(this);
        items.addAll(HistoryStore.list(this));
        if (adapter != null) adapter.notifyDataSetChanged();
        boolean has = !items.isEmpty();
        emptyView.setVisibility(has ? View.GONE : View.VISIBLE);
        list.setVisibility(has ? View.VISIBLE : View.GONE);
        if (has && requestFocus) list.requestFocus();
        refreshLiveStates(has);
    }

    /** 打开历史页时，逐条问中继：已关播的标成「已关播」，不再用旧的在播状态。 */
    private void refreshLiveStates(final boolean hasItems) {
        final List<HistoryStore.Entry> snap = new ArrayList<HistoryStore.Entry>();
        for (HistoryStore.Entry e : items) {
            if ("live".equals(e.type) && e.id != null && e.id.length() >= 6) snap.add(e);
        }
        if (snap.isEmpty()) return;
        new Thread(new Runnable() {
            public void run() {
                for (final HistoryStore.Entry e : snap) {
                    final int st = queryLive(e.id);
                    if (st < 0) continue;   // 探测失败不覆盖上次已知状态
                    ui.post(new Runnable() {
                        public void run() {
                            HistoryStore.updateLiveState(HistoryActivity.this, e.id, st);
                            e.liveStatus = st;
                            if (adapter != null) adapter.notifyDataSetChanged();
                            if (hasItems && list != null) refreshRing();
                        }
                    });
                }
            }
        }).start();
    }

    /** 列表滚动或条目重绑后，把焦点框重新贴到当前选中行；行已滚出屏幕时隐藏，避免停在空白处。 */
    private void refreshRing() {
        if (focusRing == null) return;
        list.getLocationInWindow(locTmp);
        focusRing.getLocationInWindow(locRoot);
        clipRect.set(locTmp[0] - locRoot[0], locTmp[1] - locRoot[1],
                locTmp[0] - locRoot[0] + list.getWidth(), locTmp[1] - locRoot[1] + list.getHeight());
        focusRing.setClip(clipRect);
        if (selectedRow == null || selectedRow.getParent() == null
                || selectedRow.getTop() + selectedRow.getHeight() <= list.getTop()
                || selectedRow.getTop() >= list.getBottom()) {
            focusRing.hide();
            return;
        }
        focusRing.focusOn(selectedRow, 0xFF6FD8FF, false);
    }

    private int queryLive(String rid) {
        try {
            HttpURLConnection c = (HttpURLConnection)
                    new URL(RELAY + "/room?rid=" + rid).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setUseCaches(false);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject j = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            if (j.optBoolean("ok") && j.has("status")) return j.optInt("status", -1);
        } catch (Exception ex) {
            android.util.Log.i(TAG, "历史直播状态查询失败 " + ex);
        }
        return -1;
    }

    private void open(final HistoryStore.Entry e) {
        if (e == null || e.id == null || e.id.length() == 0) return;
        if ("live".equals(e.type)) {
            openLive(e);
        } else {
            openVideo(e);
        }
    }

    private void openVideo(HistoryStore.Entry e) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("url", VIDEO_PROXY + e.id);
        i.putExtra("title", e.title == null ? "" : e.title);
        i.putExtra("author", e.author == null ? "" : e.author);
        i.putExtra("awemeId", e.id);
        i.putExtra("cover", e.cover == null ? "" : e.cover);
        if (e.position > 0) i.putExtra("startMs", (int) Math.min(e.position, Integer.MAX_VALUE));
        i.putExtra("ua", Api.desktopUa());
        i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(i);
    }

    private void openLive(final HistoryStore.Entry e) {
        final String rid = e.id == null ? "" : e.id.trim();
        if (rid.length() < 6 || !TextUtils.isDigitsOnly(rid)) {
            toast("这条直播历史缺少房间号");
            return;
        }
        toast("正在打开直播间…");
        list.setEnabled(false);
        new Thread(new Runnable() {
            public void run() {
                String body = null;
                try {
                    HttpURLConnection c = (HttpURLConnection)
                            new URL(RELAY + "/stream?rid=" + rid).openConnection();
                    c.setConnectTimeout(7000);
                    c.setReadTimeout(18000);
                    c.setUseCaches(false);
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    body = new String(bo.toByteArray(), "UTF-8");
                } catch (Exception ex) {
                    android.util.Log.i(TAG, "历史直播取流失败 " + ex);
                }
                final String resp = body;
                ui.post(new Runnable() {
                    public void run() {
                        list.setEnabled(true);
                        openLiveResult(e, rid, resp);
                    }
                });
            }
        }).start();
    }

    private void openLiveResult(HistoryStore.Entry e, String rid, String body) {
        try {
            if (body == null) {
                toast("获取直播流失败，请稍后再试");
                return;
            }
            JSONObject j = new JSONObject(body);
            String hls = j.optString("hls", "");
            String flv = j.optString("flv", "");
            String u = hls.length() > 0 ? hls : flv;
            if (j.optBoolean("ok") && u.length() > 0) {
                Intent i = new Intent(this, LiveRoomActivity.class);
                i.putExtra("url", u);
                i.putExtra("url2", flv);
                i.putExtra("nick", j.optString("nick", e.author == null ? "" : e.author));
                i.putExtra("title", j.optString("title", e.title == null ? "" : e.title));
                i.putExtra("online", j.optInt("count", 0));
                i.putExtra("avatar", e.cover == null ? "" : e.cover);
                i.putExtra("rid", rid);
                i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(i);
            } else {
                toast("主播当前未开播，或暂时取不到直播流");
            }
        } catch (Exception ex) {
            toast("直播信息解析失败");
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private class HistoryAdapter extends BaseAdapter {
        public int getCount() {
            return items.size();
        }

        public Object getItem(int pos) {
            return items.get(pos);
        }

        public long getItemId(int pos) {
            return pos;
        }

        public View getView(int pos, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(HistoryActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(14), dp(14), dp(14));
                row.setBackgroundColor(Color.parseColor("#111116"));

                RoundedImageView cover = new RoundedImageView(HistoryActivity.this, dp(10));
                cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cover.setBackgroundColor(Color.parseColor("#1B1B22"));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(210), dp(118));
                clp.rightMargin = dp(18);
                row.addView(cover, clp);

                LinearLayout texts = new LinearLayout(HistoryActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setGravity(Gravity.CENTER_VERTICAL);

                LinearLayout top = new LinearLayout(HistoryActivity.this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                TextView badge = new TextView(HistoryActivity.this);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                badge.setTextColor(Color.WHITE);
                badge.setPadding(dp(8), dp(2), dp(8), dp(2));
                top.addView(badge, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                TextView title = new TextView(HistoryActivity.this);
                title.setTextColor(Color.WHITE);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tlp.leftMargin = dp(10);
                top.addView(title, tlp);
                texts.addView(top);

                TextView meta = new TextView(HistoryActivity.this);
                meta.setTextColor(Color.parseColor("#A8A8B0"));
                meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                meta.setPadding(0, dp(7), 0, 0);
                texts.addView(meta);

                TextView sub = new TextView(HistoryActivity.this);
                sub.setTextColor(Color.parseColor("#25F4EE"));
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                sub.setPadding(0, dp(4), 0, 0);
                texts.addView(sub);

                row.addView(texts, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                h = new Holder();
                h.cover = cover;
                h.badge = badge;
                h.title = title;
                h.meta = meta;
                h.sub = sub;
                row.setTag(h);
                convertView = row;
            } else {
                h = (Holder) convertView.getTag();
            }

            HistoryStore.Entry e = items.get(pos);
            String typ = "live".equals(e.type) ? "直播" : "视频";
            h.badge.setText(typ);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(4));
            bg.setColor(Color.parseColor("live".equals(e.type) ? "#FF2C55" : "#2E9BFF"));
            h.badge.setBackground(bg);
            h.title.setText(e.title == null || e.title.length() == 0 ? "未命名" : e.title);
            String who = e.author == null || e.author.length() == 0 ? "未知作者" : e.author;
            h.meta.setText(who + " · " + timeText(e.ts));
            if ("live".equals(e.type)) {
                if (e.liveStatus == 4) {
                    h.sub.setText("已关播 · 点击查看是否重新开播");
                    h.sub.setTextColor(Color.parseColor("#FF8A8A"));
                } else {
                    h.sub.setText(e.liveStatus == 2 ? "在播 · 点击进入直播间" : "点击进入直播间");
                    h.sub.setTextColor(Color.parseColor("#25F4EE"));
                }
            } else if (e.position > 0) {
                h.sub.setTextColor(Color.parseColor("#25F4EE"));
                h.sub.setText("看到 " + fmt(e.position) + (e.duration > 0 ? " / " + fmt(e.duration) : " · 点击继续播放"));
            } else {
                h.sub.setTextColor(Color.parseColor("#25F4EE"));
                h.sub.setText("点击重新播放");
            }
            if (e.cover != null && e.cover.length() > 0) {
                ImageLoader.get().load(e.cover, h.cover, dp(220));
            } else {
                h.cover.setImageDrawable(null);
            }
            return convertView;
        }
    }

    private static class Holder {
        RoundedImageView cover;
        TextView badge;
        TextView title;
        TextView meta;
        TextView sub;
    }

    private String timeText(long ts) {
        if (ts <= 0) return "";
        long diff = System.currentTimeMillis() - ts;
        if (diff < 60000) return "刚刚";
        if (diff < 3600000) return (diff / 60000) + " 分钟前";
        if (diff < 86400000L) return (diff / 3600000) + " 小时前";
        if (diff < 7 * 86400000L) return (diff / 86400000L) + " 天前";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ts));
    }

    private static String fmt(long ms) {
        int s = (int) (ms / 1000);
        if (s < 0) s = 0;
        return String.format(Locale.CHINA, "%02d:%02d", s / 60, s % 60);
    }
}
