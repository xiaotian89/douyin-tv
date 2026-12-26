package com.clawton.douyintv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * 播放页右侧评论面板：评论列表 + 关注作者。
 *
 * 评论、关注都走 NAS 中继（192.168.2.70:8932）；关注实际由 NAS 上的
 * 已登录 Chromium 点一次按钮完成，避免裸接口 403。
 */
public class CommentsPanel {

    private static final String TAG = "DouyinTV";
    private static final String RELAY = "http://192.168.2.70:8932";
    /** 本次进程里对作者做的关注/取消操作，换台再点回来仍保持正确状态 */
    private static final HashMap<String, Boolean> KNOWN = new HashMap<String, Boolean>();

    private static class Reply {
        String nick = "";
        String text = "";
        String ip = "";
        String replyTo = "";
        int digg = 0;
    }

    private static class Comment {
        String cid = "";
        String nick = "";
        String text = "";
        String ip = "";
        int digg = 0;
        int reply = 0;
        boolean expanded = false;
        boolean replyLoaded = false;
        boolean replyLoading = false;
        boolean replyMore = false;
        int replyCursor = 0;
        String replyError = "";
        final ArrayList<Reply> replies = new ArrayList<Reply>();
    }

    private final Activity act;
    private final FrameLayout root;
    private LinearLayout panel;
    private TextView header;
    private TextView followBtn;
    private ListView list;
    private CommentAdapter adapter;
    private final ArrayList<Comment> comments = new ArrayList<Comment>();

    private boolean open = false;
    private boolean loading = false;
    private boolean hasMore = true;
    private int total = 0;
    private int cursor = 0;
    private String loadedAweme = "";
    private String awemeId = "";
    private String author = "";
    private String authorUid = "";
    private String authorSecUid = "";
    private boolean followed = false;
    private boolean following = false;
    private boolean removing = false;

    public CommentsPanel(Activity activity, FrameLayout root) {
        this.act = activity;
        this.root = root;
        build();
    }

    public boolean isOpen() {
        return open;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                act.getResources().getDisplayMetrics());
    }

    private void toast(String s) {
        Toast.makeText(act, s, Toast.LENGTH_SHORT).show();
    }

    private GradientDrawable roundBg(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private void build() {
        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        int width = Math.max(dp(340), Math.min(dp(500), screenW * 42 / 100));
        panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF14141C);
        panel.setPadding(dp(18), dp(16), dp(18), dp(18));
        panel.setClickable(true);
        panel.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width,
                FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END);
        panel.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        header = new TextView(act);
        header.setText("评论");
        header.setTextColor(Color.WHITE);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        header.setSingleLine(true);
        top.addView(header, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView hint = new TextView(act);
        hint.setText("MENU 关 · OK 看回复");
        hint.setTextColor(0xFF8A8A99);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        top.addView(hint);
        panel.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        followBtn = new TextView(act);
        followBtn.setId(View.generateViewId());
        followBtn.setText("+ 关注");
        followBtn.setTextColor(Color.WHITE);
        followBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        followBtn.setGravity(Gravity.CENTER);
        followBtn.setSingleLine(true);
        followBtn.setEllipsize(TextUtils.TruncateAt.END);
        followBtn.setPadding(dp(10), dp(9), dp(10), dp(9));
        followBtn.setFocusable(true);
        followBtn.setBackground(roundBg(0xFFFE2C55, dp(8)));
        followBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doFollow();
            }
        });
        followBtn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!following) {
                    v.setBackground(roundBg(hasFocus ? 0xFFFF5C7A : 0xFFFE2C55, dp(8)));
                }
            }
        });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fp.topMargin = dp(12);
        fp.bottomMargin = dp(10);
        panel.addView(followBtn, fp);

        list = new ListView(act);
        list.setId(View.generateViewId());
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(new ColorDrawable(0x33FFFFFF));
        list.setCacheColorHint(0);
        list.setVerticalScrollBarEnabled(true);
        list.setFocusable(true);
        adapter = new CommentAdapter();
        list.setAdapter(adapter);
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(android.widget.AbsListView view, int scrollState) {
            }

            @Override
            public void onScroll(android.widget.AbsListView view, int firstVisibleItem,
                                 int visibleItemCount, int totalItemCount) {
                if (totalItemCount > 0 && firstVisibleItem + visibleItemCount >= totalItemCount - 3
                        && hasMore && !loading && comments.size() > 0) {
                    loadPage(false);
                }
            }
        });
        list.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN
                        && keyCode == KeyEvent.KEYCODE_DPAD_UP
                        && list.getSelectedItemPosition() <= 0) {
                    followBtn.requestFocus();
                    return true;
                }
                return false;
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                toggleReplies(position);
            }
        });
        followBtn.setNextFocusDownId(list.getId());
        list.setNextFocusUpId(followBtn.getId());
        panel.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(panel);
    }

    public void open(String awemeId, String author, String uid, String secUid, int followStatus) {
        if (awemeId == null) awemeId = "";
        this.awemeId = awemeId;
        this.author = author == null ? "" : author;
        this.authorUid = uid == null ? "" : uid;
        this.authorSecUid = secUid == null ? "" : secUid;
        Boolean known = KNOWN.get(stateKey());
        this.followed = known != null ? known.booleanValue() : (followStatus == 1);
        open = true;
        panel.setVisibility(View.VISIBLE);
        panel.bringToFront();
        updateFollowButton();
        if (!awemeId.equals(loadedAweme)) {
            loadedAweme = awemeId;
            comments.clear();
            adapter.notifyDataSetChanged();
            cursor = 0;
            total = 0;
            hasMore = true;
            updateHeader("加载中…");
            if (awemeId.length() == 0) {
                updateHeader("没有作品 ID");
            } else {
                loadPage(true);
            }
        } else {
            updateHeader(null);
        }
        followBtn.requestFocus();
        Log.i(TAG, "COMMENTS open aweme=" + awemeId + " author=" + this.author
                + " followed=" + followed + " total=" + total);
    }

    public void close() {
        if (!open) return;
        open = false;
        panel.setVisibility(View.GONE);
        Log.i(TAG, "COMMENTS close");
    }

    private void updateHeader(String forced) {
        if (forced != null) {
            header.setText("评论 · " + forced);
        } else if (loading && total == 0) {
            header.setText("评论 · 加载中…");
        } else {
            header.setText("评论 · " + total);
        }
    }

    private void updateFollowButton() {
        if (following) {
            followBtn.setText(removing ? "取消中…" : "关注中…");
            followBtn.setBackground(roundBg(0xFF5A2A35, dp(8)));
            return;
        }
        String name = author.length() > 0 ? author : "作者";
        if (name.length() > 12) name = name.substring(0, 12) + "…";
        followBtn.setText(followed ? "✓ 已关注 " + name : "+ 关注 " + name);
        followBtn.setBackground(roundBg(followed ? 0xFF2E2E3A : 0xFFFE2C55, dp(8)));
    }

    private String stateKey() {
        return authorUid.length() > 0 ? authorUid : authorSecUid;
    }

    private void doFollow() {
        if (following) return;
        if (followed) {
            confirmUnfollow();
            return;
        }
        sendFollowAction(1);
    }

    private void confirmUnfollow() {
        String name = author.length() > 0 ? author : "作者";
        new AlertDialog.Builder(act)
                .setTitle("取消关注")
                .setMessage("确定不再关注「" + name + "」？")
                .setNegativeButton("再想想", null)
                .setPositiveButton("取消关注", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        sendFollowAction(0);
                    }
                })
                .show();
    }

    private void sendFollowAction(final int type) {
        if (following) return;
        if (type == 1 && followed) return;
        if (type == 0 && !followed) return;
        final String fAuthor = author;
        final String key = stateKey();
        following = true;
        removing = (type == 0);
        updateFollowButton();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result = "";
                String err = "";
                boolean ok = false;
                try {
                    JSONObject body = new JSONObject();
                    body.put("user_id", authorUid);
                    body.put("sec_user_id", authorSecUid);
                    body.put("type", type);
                    result = postJson(RELAY + "/follow", body.toString());
                    JSONObject j = new JSONObject(result);
                    ok = j.optBoolean("ok", false);
                    if (!ok) err = j.optString("err", type == 1 ? "关注失败" : "取消失败");
                    if (ok && key.length() > 0) {
                        KNOWN.put(key, Boolean.valueOf(type == 1));
                    }
                } catch (Exception e) {
                    err = type == 1 ? "关注请求失败" : "取消关注请求失败";
                    Log.w(TAG, "COMMENTS follow error " + e);
                }
                final boolean fok = ok;
                final String ferr = err;
                final int ftype = type;
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        following = false;
                        removing = false;
                        if (fok) {
                            followed = (ftype == 1);
                            updateFollowButton();
                            toast(ftype == 1 ? ("已关注 " + fAuthor) : "已取消关注");
                        } else {
                            updateFollowButton();
                            toast((ftype == 1 ? "关注失败：" : "取消失败：") + ferr);
                        }
                        Log.i(TAG, "COMMENTS action type=" + ftype + " ok=" + fok + " err=" + ferr);
                    }
                });
            }
        }).start();
    }

    private void toggleReplies(int position) {
        if (position < 0 || position >= comments.size()) return;
        Comment c = comments.get(position);
        if (c.reply <= 0 && c.replies.isEmpty()) return;
        if (!c.expanded) {
            c.expanded = true;
            adapter.notifyDataSetChanged();
            if (!c.replyLoaded && !c.replyLoading) loadReplies(c);
        } else if (!c.replyLoaded && !c.replyLoading) {
            loadReplies(c);
        } else if (!c.replyLoading) {
            c.expanded = false;
            adapter.notifyDataSetChanged();
        }
    }

    private void loadReplies(final Comment c) {
        if (c.replyLoading || c.replyLoaded) return;
        if (c.cid.length() == 0) {
            c.replyError = "这条评论没有回复 ID";
            adapter.notifyDataSetChanged();
            return;
        }
        c.replyLoading = true;
        c.replyError = "";
        adapter.notifyDataSetChanged();
        final String aid = awemeId;
        final String cid = c.cid;
        final int cur = c.replyCursor;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = RELAY + "/replies?aweme_id=" + aid + "&comment_id=" + cid + "&cursor=" + cur;
                    String body = get(url);
                    JSONObject j = new JSONObject(body);
                    if (!j.optBoolean("ok", false)) {
                        throw new Exception(j.optString("err", "回复加载失败"));
                    }
                    final int newTotal = j.optInt("total", c.reply);
                    final boolean more = j.optBoolean("has_more", false);
                    final int nextCursor = j.optInt("cursor", cur);
                    JSONArray arr = j.optJSONArray("replies");
                    final ArrayList<Reply> add = new ArrayList<Reply>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            Reply r = new Reply();
                            r.nick = o.optString("nick", "");
                            r.text = o.optString("text", "");
                            r.ip = o.optString("ip", "");
                            r.replyTo = o.optString("reply_to", "");
                            r.digg = o.optInt("digg", 0);
                            add.add(r);
                        }
                    }
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            c.replyLoading = false;
                            c.replyLoaded = true;
                            c.replyError = "";
                            c.replyMore = more;
                            c.replyCursor = nextCursor;
                            if (newTotal > 0) c.reply = newTotal;
                            c.replies.addAll(add);
                            adapter.notifyDataSetChanged();
                            Log.i(TAG, "COMMENTS replies cid=" + cid + " add=" + add.size()
                                    + " total=" + c.reply + " more=" + more);
                        }
                    });
                } catch (final Exception e) {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            c.replyLoading = false;
                            c.replyLoaded = false;
                            c.replyError = "回复加载失败，再按 OK 重试";
                            adapter.notifyDataSetChanged();
                            Log.w(TAG, "COMMENTS replies error " + e);
                        }
                    });
                }
            }
        }).start();
    }

    private void loadPage(final boolean first) {
        if (loading) return;
        loading = true;
        updateHeader(null);
        final String id = awemeId;
        final int cur = cursor;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = RELAY + "/comments?aweme_id=" + id + "&cursor=" + cur;
                    String body = get(url);
                    JSONObject j = new JSONObject(body);
                    if (!j.optBoolean("ok", false)) {
                        throw new Exception(j.optString("err", "评论加载失败"));
                    }
                    final int newTotal = j.optInt("total", total);
                    final boolean more = j.optBoolean("has_more", false);
                    final int nextCursor = j.optInt("cursor", cur);
                    JSONArray arr = j.optJSONArray("comments");
                    final ArrayList<Comment> add = new ArrayList<Comment>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            Comment c = new Comment();
                            c.cid = o.optString("cid", "");
                            c.nick = o.optString("nick", "");
                            c.text = o.optString("text", "");
                            c.ip = o.optString("ip", "");
                            c.digg = o.optInt("digg", 0);
                            c.reply = o.optInt("reply", 0);
                            add.add(c);
                        }
                    }
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            loading = false;
                            if (!id.equals(awemeId)) return;
                            total = newTotal;
                            hasMore = more;
                            cursor = nextCursor;
                            comments.addAll(add);
                            adapter.notifyDataSetChanged();
                            updateHeader(null);
                            Log.i(TAG, "COMMENTS page first=" + first + " add=" + add.size()
                                    + " total=" + total + " more=" + more);
                        }
                    });
                } catch (final Exception e) {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            loading = false;
                            loadedAweme = "";
                            updateHeader("加载失败");
                            Log.w(TAG, "COMMENTS load error " + e);
                        }
                    });
                }
            }
        }).start();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        c.setRequestMethod("GET");
        try {
            int code = c.getResponseCode();
            java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return "";
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    private static String postJson(String url, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(75000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        byte[] data = json.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(data.length);
        OutputStream os = c.getOutputStream();
        os.write(data);
        os.close();
        try {
            int code = c.getResponseCode();
            java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return "";
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    private class CommentAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return comments.size();
        }

        @Override
        public Object getItem(int position) {
            return comments.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView tv;
            if (convertView instanceof TextView) {
                tv = (TextView) convertView;
            } else {
                tv = new TextView(act);
                tv.setTextColor(0xFFE6E6EE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                tv.setLineSpacing(0, 1.12f);
                tv.setPadding(dp(4), dp(10), dp(4), dp(10));
                tv.setFocusable(false);
                tv.setFocusableInTouchMode(false);
            }
            Comment c = comments.get(position);
            StringBuilder sb = new StringBuilder();
            sb.append(c.nick);
            if (c.ip.length() > 0) sb.append(" · ").append(c.ip);
            sb.append("\n").append(c.text);
            if (c.digg > 0 || c.reply > 0) {
                sb.append("\n");
                if (c.digg > 0) sb.append("赞 ").append(c.digg);
                if (c.digg > 0 && c.reply > 0) sb.append("   ");
                if (c.reply > 0) {
                    sb.append("回复 ").append(c.reply);
                    if (!c.expanded) sb.append("（按 OK 展开）");
                    else sb.append("（按 OK 收起）");
                }
            }
            if (c.expanded) {
                if (c.replyLoading) {
                    sb.append("\n\n    回复加载中…");
                } else if (!c.replyLoaded && c.replyError.length() > 0) {
                    sb.append("\n\n    ").append(c.replyError);
                } else if (c.replyLoaded && c.replies.isEmpty()) {
                    sb.append("\n\n    暂无回复");
                } else {
                    for (Reply r : c.replies) {
                        sb.append("\n\n    ↳ ").append(r.nick);
                        if (r.replyTo.length() > 0) sb.append(" 回复 ").append(r.replyTo);
                        sb.append("：").append(r.text);
                        if (r.digg > 0) sb.append("（赞 ").append(r.digg).append("）");
                    }
                    if (c.replyMore) {
                        sb.append("\n\n    仅展开前 ").append(c.replies.size()).append(" 条，还有更多回复");
                    }
                }
            }
            tv.setText(sb.toString());
            return tv;
        }
    }
}
