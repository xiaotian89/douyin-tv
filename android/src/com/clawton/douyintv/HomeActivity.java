package com.clawton.douyintv;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 首页：四个入口 + 缩略图背景。
 *
 * 卡片背景是从中继拉来的真实封面（直播房间封面 / 作者头像），
 * 上面压一层左深右浅的渐变，保证文字在大屏上读得清。
 */
public class HomeActivity extends BaseActivity {

    private static final String TAG = "DouyinTV";
    private static final String SP = "douyintv";
    private static final String RELAY = "http://192.168.2.70:8912";
    private static final String[] BG_SLIDES = {
            "/bg/feed.jpg", "/bg/history.jpg", "/bg/live.jpg", "/bg/follow.jpg", "/bg/account.jpg"
    };

    private ImageView bgBack;
    private FocusRingView focusRing;
    private static final String BG_LAST_KEY = "home_bg_last";

    private TextView statusView;
    private TextView liveSub;
    private TextView accountSub;

    private ImageView liveBg, followBg, feedBg, historyBg, accountBg;
    private TextView accountInitial;
    private TextView historySub;
    private ImageView accountAvatar;
    private View liveScrim;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    /**
     * 判断这次启动是不是「开机自启」类的后台拉起来源。
     * 盒子系统里的自动启动 App（com.autoapp.autostart）开机 15 秒后会调用
     * getLaunchIntentForPackage 正常启动本 App —— 跟用户点图标完全一样，
     * 只能用「调用方包名」区分：它是 getReferrer()/getCallingPackage 能看到的。
     */
    /** 本次是不是「开机自启」的静默拉起（见 onResume 里真正退后台） */
    private boolean silentPending = false;
    /** 静默启动时把界面藏起来（透明+不拦截按键），进程留着预热 */
    private boolean silentHidden = false;
    private View rootView = null;

    private void dbg(String s) {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "boot_debug.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, true);
            w.write(System.currentTimeMillis() + " " + s + "\n");
            w.close();
        } catch (Exception ignored) {
        }
    }

    private boolean isSilentLaunch() {
        try {
            if (getIntent() != null && getIntent().getBooleanExtra("boot_silent", false)) return true;
            android.net.Uri ref = getReferrer();
            String pkg = ref == null ? "" : String.valueOf(ref.getAuthority());
            if (pkg.startsWith("com.autoapp.autostart")) return true;
            // Android 9 没有公开 getLaunchedFromPackage（API 30+），反射取；
            // 系统「自动启动」App 是开机后拉起首页的唯一外部来源。
            try {
                java.lang.reflect.Method m = android.app.Activity.class
                        .getMethod("getLaunchedFromPackage");
                Object v = m.invoke(this);
                if (v != null && String.valueOf(v).startsWith("com.autoapp.autostart")) return true;
            } catch (Throwable ignored) {
            }
            try {
                android.app.ActivityManager am = (android.app.ActivityManager)
                        getSystemService(android.content.Context.ACTIVITY_SERVICE);
                java.util.List<android.app.ActivityManager.RunningTaskInfo> tasks =
                        am.getRunningTasks(1);
                if (tasks != null && !tasks.isEmpty()) {
                    String lp = tasks.get(0).baseActivity == null ? ""
                            : String.valueOf(tasks.get(0).baseActivity.getPackageName());
                    if (lp.startsWith("com.autoapp.autostart")) return true;
                }
            } catch (Throwable ignored) {
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 开机自启（BootReceiver / 系统自动启动 App）→ 退后台不占屏。
        // 注意：onCreate 时窗口还没 attach，这时 moveTaskToBack 不生效，
        // 所以记下来，等 onResume 再退（实测过，onCreate 里退不掉）。
        silentPending = isSilentLaunch();
        dbg("onCreate silentPending=" + silentPending + " action=" + (getIntent()==null?"-":getIntent().getAction())
                + " bootSilent=" + (getIntent()==null?"-":getIntent().getBooleanExtra("boot_silent", false)));
        ImageLoader.init(getApplicationContext());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0B0E"));
        focusRing = new FocusRingView(this);

        // 每次打开 App 换一张整屏海报，不做自动轮播
        bgBack = new ImageView(this);
        bgBack.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgBack.setAlpha(1f);
        root.addView(bgBack, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View shade = new View(this);
        GradientDrawable shadeBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xD00A0A0E, 0x900A0A0E, 0x400A0A0E});
        shade.setBackground(shadeBg);
        root.addView(shade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(56), dp(40), dp(56), dp(28));

        // ── 顶部：品牌 + 登录状态 ──
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout brandBox = new LinearLayout(this);
        brandBox.setOrientation(LinearLayout.VERTICAL);

        TextView brand = new TextView(this);
        brand.setText("抖音 TV");
        brand.setTextColor(Color.WHITE);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        brand.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        brandBox.addView(brand);

        TextView brandSub = new TextView(this);
        brandSub.setText("大屏上看直播和关注");
        brandSub.setTextColor(Color.parseColor("#7A7A85"));
        brandSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        brandSub.setPadding(0, dp(4), 0, 0);
        brandBox.addView(brandSub);

        header.addView(brandBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusView = new TextView(this);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        statusView.setPadding(dp(18), dp(9), dp(18), dp(9));
        header.addView(statusView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        wrap.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View gap = new View(this);
        wrap.addView(gap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        // ── 中间：直播/关注/推荐 + 历史/账号 ──
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        FrameLayout liveCard = card(0, "直播", "关注的人正在播", "#FF2C55", new Runnable() {
            public void run() {
                startActivity(new Intent(HomeActivity.this, LiveGridActivity.class));
            }
        });
        FrameLayout followCard = card(1, "关注", "关注的人的新作品", "#7C5CFF", new Runnable() {
            public void run() {
                Intent i = new Intent(HomeActivity.this, FeedActivity.class);
                i.putExtra("mode", "follow");
                startActivity(i);
            }
        });
        FrameLayout feedCard = card(2, "推荐", "看抖音推荐", "#2E9BFF", new Runnable() {
            public void run() {
                startActivity(new Intent(HomeActivity.this, FeedActivity.class));
            }
        });
        FrameLayout historyCard = card(4, "历史", "看过的视频和直播", "#FFB020", new Runnable() {
            public void run() {
                startActivity(new Intent(HomeActivity.this, HistoryActivity.class));
            }
        });
        FrameLayout accountCard = card(3, "账号", "扫码登录", "#7A7A8C", new Runnable() {
            public void run() {
                startActivity(new Intent(HomeActivity.this, LoginActivity.class));
            }
        });

        row1.addView(liveCard, cardLp(1f, true));
        row1.addView(followCard, cardLp(1f, true));
        row1.addView(feedCard, cardLp(1f, false));
        row2.addView(historyCard, cardLp(2f, true));
        row2.addView(accountCard, cardLp(1f, false));

        wrap.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        r2lp.topMargin = dp(18);
        wrap.addView(row2, r2lp);

        TextView hint = new TextView(this);
        hint.setText("方向键 选择    OK 进入    返回 退出");
        hint.setTextColor(Color.parseColor("#7C7C88"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        hint.setPadding(0, dp(20), 0, 0);
        wrap.addView(hint);

        root.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(focusRing, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        rootView = root;
        if (silentPending) {
            silentHidden = true;
            root.setVisibility(View.INVISIBLE);
            dbg("onCreate: 静默启动，界面已隐藏");
        }

        liveCard.requestFocus();
        loadCovers();
        refreshMyAvatar();
        pickBackground();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (silentPending) {
            silentPending = false;
            dbg("onResume silent: 保持静默（不显示界面）");
            return;
        }
        if (silentHidden) {
            // 用户后来点开（onResume 再来一次）→ 恢复显示
            silentHidden = false;
            if (rootView != null) {
                rootView.setVisibility(View.VISIBLE);
                rootView.setAlpha(1f);
            }
            dbg("onResume: 恢复显示");
        }
        refreshLoginState();
        refreshHistoryCount();
    }

    /** 每次打开首页换下一张海报（持久化上次索引，不会连续重复） */
    private void pickBackground() {
        SharedPreferences sp = getSharedPreferences(SP, MODE_PRIVATE);
        int last = sp.getInt(BG_LAST_KEY, -1);
        int next;
        if (last < 0) {
            next = (int) (System.currentTimeMillis() % BG_SLIDES.length);
        } else {
            next = (last + 1) % BG_SLIDES.length;
        }
        sp.edit().putInt(BG_LAST_KEY, next).apply();
        ImageLoader.get().loadLarge(RELAY + BG_SLIDES[next], 900, new ImageLoader.OnBitmap() {
            public void done(final Bitmap b) {
                if (b == null || bgBack == null) return;
                bgBack.setImageBitmap(b);
                bgBack.setAlpha(0f);
                bgBack.animate().alpha(1f).setDuration(500).start();
            }
        });
    }

    private void refreshHistoryCount() {
        if (historySub == null) return;
        int n = HistoryStore.list(this).size();
        historySub.setText(n > 0 ? (n + " 条记录 · 继续观看") : "看过的视频和直播");
    }

    // ───────────────────── 背景封面 ─────────────────────

    /** 拉一次在播数量 + 我的头像；整屏背景由海报轮播负责 */
    private void loadCovers() {
        new Thread(new Runnable() {
            public void run() {
                String body = httpGet(RELAY + "/follow");
                int total = 0;
                if (body != null) {
                    try {
                        total = new JSONObject(body).optInt("total");
                    } catch (Exception ignored) {
                    }
                }
                final int fTotal = total;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (accountAvatar != null) {
                            long slot = System.currentTimeMillis() / 3600000L;   // 每小时换一次key
                            ImageLoader.get().load(Cache.img(RELAY + "/bg/me.jpg?v=" + slot, 300),
                                    accountAvatar, dp(400));
                        }
                        if (fTotal > 0 && liveSub != null) {
                            liveSub.setText("正在播 · " + fTotal + " 个直播间");
                        }
                    }
                });
            }
        }).start();
    }

    /** 让服务端刷新我的头像（要开网页，慢，放后台），回来再更新界面 */
    private void refreshMyAvatar() {
        new Thread(new Runnable() {
            public void run() {
                final String me = httpGetSlow(RELAY + "/me/refresh", 90000);
                if (me == null) return;
                String nick = "";
                boolean ok = false;
                try {
                    JSONObject o = new JSONObject(me);
                    ok = o.optBoolean("ok");
                    nick = o.optString("nick", "");
                } catch (Exception ignored) {
                }
                final boolean fOk = ok;
                final String fNick = nick;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (fOk && accountAvatar != null) {
                            long slot = System.currentTimeMillis() / 3600000L;
                            ImageLoader.get().load(Cache.img(RELAY + "/bg/me.jpg?v=" + slot, 300),
                                    accountAvatar, dp(400));
                        }
                        String clean = cleanNick(fNick);
                        if (clean.length() == 0 && accountSub != null) {
                            accountSub.setText("切换账号");
                        }
                        if (clean.length() > 0) {
                            if (accountSub != null) accountSub.setText(clean);
                            if (accountInitial != null) {
                                accountInitial.setText(clean.substring(0, 1));
                            }
                        }
                    }
                });
            }
        }).start();
    }

    /** 昵称里常有装饰字符（孟加拉字母之类），电视上会显示成乱码，只留中文/英文/数字 */
    private String cleanNick(String n) {
        if (n == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || (c >= 0x4E00 && c <= 0x9FFF);
            if (ok) sb.append(c);
        }
        return sb.toString().trim();
    }

    private String httpGetSlow(String url, int readMs) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(readMs);
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private String httpGet(String url) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(12000);
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private LinearLayout.LayoutParams cardLp(float weight, boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight);
        if (left) lp.rightMargin = dp(18);
        return lp;
    }

    // ───────────────────── 卡片 ─────────────────────

    /** kind: 0 直播 / 1 关注 / 2 推荐 / 3 账号 / 4 历史 */
    private FrameLayout card(int kind, final String title, final String desc, String accent,
                             final Runnable action) {
        final int accentInt = Color.parseColor(accent);
        final FrameLayout box = new FrameLayout(this);
        box.setFocusable(true);
        box.setFocusableInTouchMode(true);
        box.setBackground(cardBg(false, accentInt));

        // 背景缩略图（圆角同卡片）
        final RoundedImageView bg = new RoundedImageView(this, dp(18));
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (kind == 3 || kind == 4) {
            GradientDrawable plain = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF23232C, 0xFF121216});
            bg.setBackground(plain);
        } else {
            bg.setBackgroundColor(Color.parseColor("#15151B"));
        }
        bg.setVisibility(View.GONE);
        box.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 玻璃卡内的左深右浅蒙层，右侧透出整屏海报
        final View scrim = new View(this);
        GradientDrawable scrimBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x800A0A0D, 0x260A0A0D, 0x00000000});
        scrimBg.setCornerRadius(dp(18));
        scrim.setBackground(scrimBg);
        scrim.setVisibility(View.GONE);
        box.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 文字内容
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setPadding(dp(24), dp(24), kind == 3 ? dp(154) : dp(24), dp(24));

        final View bar = new View(this);
        final GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.parseColor(accent));
        barBg.setCornerRadius(dp(3));
        bar.setBackground(barBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(6), dp(56));
        blp.gravity = Gravity.CENTER_VERTICAL;
        blp.rightMargin = dp(22);
        content.addView(bar, blp);

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setShadowLayer(dp(4), 0, dp(1), 0xAA000000);
        text.addView(t);

        final TextView sub = new TextView(this);
        sub.setText(desc);
        sub.setTextColor(Color.parseColor("#E0E0EA"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sub.setPadding(0, dp(8), 0, 0);
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setShadowLayer(dp(3), 0, dp(1), 0xAA000000);
        text.addView(sub);

        content.addView(text, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 账号卡没有封面，加个淡圆环做装饰，别看着像加载失败
        if (kind == 3) {
            final TextView initial = new TextView(this);
            initial.setText("我");
            initial.setTextColor(0x66FFFFFF);
            initial.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
            initial.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            initial.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(128), dp(128));
            ilp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            ilp.rightMargin = dp(28);
            box.addView(initial, ilp);
            accountInitial = initial;

            RoundedImageView av = new RoundedImageView(this, dp(70));   // 圆形头像
            av.setScaleType(ImageView.ScaleType.CENTER_CROP);
            FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(104), dp(104));
            alp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            alp.rightMargin = dp(40);
            box.addView(av, alp);
            accountAvatar = av;

            View ring = new View(this);
            GradientDrawable rg = new GradientDrawable();
            rg.setShape(GradientDrawable.OVAL);
            rg.setColor(0x00000000);
            rg.setStroke(dp(2), 0x24FFFFFF);
            ring.setBackground(rg);
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(128), dp(128));
            rlp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            rlp.rightMargin = dp(28);
            box.addView(ring, rlp);
        }

        // 焦点/边界描边必须画在最上层，否则会被封面图盖住
        final View borderView = new View(this);
        borderView.setFocusable(false);
        borderView.setClickable(false);
        borderView.setBackground(borderBg(false, accentInt));
        box.addView(borderView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 暴露给外部做动态更新
        if (kind == 0) {
            liveSub = sub;
            liveBg = bg;
            liveScrim = scrim;
        } else if (kind == 1) {
            followBg = bg;
        } else if (kind == 2) {
            feedBg = bg;
        } else if (kind == 4) {
            historySub = sub;
            historyBg = bg;
        } else {
            accountSub = sub;
            accountBg = bg;
        }

        box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) {
                if (has) {
                    if (focusRing != null) focusRing.focusOn(v, accentInt, true);
                    borderView.animate().alpha(0f).setDuration(110).start();
                    sub.setTextColor(Color.WHITE);
                } else {
                    borderView.animate().alpha(1f).setDuration(140).start();
                    sub.setTextColor(Color.parseColor("#E0E0EA"));
                }
                barBg.setColor(accentInt);
            }
        });
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    action.run();
                } catch (Exception e) {
                    android.util.Log.e(TAG, "入口启动失败 " + title, e);
                }
            }
        });
        return box;
    }

    private GradientDrawable cardBg(boolean focused, int accent) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(22));
        g.setColor(0x00000000);       // 透明卡：只留轮廓
        return g;
    }

    /** 描边叠在最上层：未选中 2dp 灰边，选中 4dp 白边 + 彩色外发光 */
    private Drawable borderBg(boolean focused, int accent) {
        if (!focused) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(22));
            g.setColor(Color.TRANSPARENT);
            g.setStroke(dp(1.5f), 0x66FFFFFF);
            return g;
        }
        GradientDrawable glow = new GradientDrawable();
        glow.setCornerRadius(dp(25));
        glow.setColor(Color.TRANSPARENT);
        glow.setStroke(dp(6), (accent & 0x00FFFFFF) | 0x33000000);
        GradientDrawable border = new GradientDrawable();
        border.setCornerRadius(dp(22));
        border.setColor(Color.TRANSPARENT);
        border.setStroke(dp(2), accent);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{glow, border});
        ld.setLayerInset(1, dp(1), dp(1), dp(1), dp(1));
        return ld;
    }

    /** 画登录态胶囊：logged=本地cookie或服务端已确认；unknown=正在确认，先不惊吓用户 */
    private void drawLoginPill(boolean logged, boolean unknown, String nick) {
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(14));
        if (logged) {
            pill.setColor(Color.parseColor("#16241A"));
            pill.setStroke(dp(1), Color.parseColor("#2F6B3A"));
            statusView.setText("● 已登录" + (nick.length() > 0 ? " · " + nick : ""));
            statusView.setTextColor(Color.parseColor("#7BD88F"));
            if (accountSub != null) accountSub.setText(nick.length() > 0 ? nick : "切换账号");
            if (accountInitial != null) {
                accountInitial.setText(nick.length() > 0 ? nick.substring(0, 1) : "我");
            }
        } else if (unknown) {
            pill.setColor(Color.parseColor("#1A1E24"));
            pill.setStroke(dp(1), Color.parseColor("#3A4250"));
            statusView.setText("● 正在确认登录…");
            statusView.setTextColor(Color.parseColor("#A9B4C4"));
        } else {
            pill.setColor(Color.parseColor("#241A12"));
            pill.setStroke(dp(1), Color.parseColor("#6B4A2F"));
            statusView.setText("● 未登录 · 去「账号」扫码");
            statusView.setTextColor(Color.parseColor("#FFB74D"));
            if (accountSub != null) accountSub.setText("扫码登录");
        }
        statusView.setBackground(pill);
    }

    /** 登录态胶囊 */
    private void refreshLoginState() {
        boolean logged = false;
        String nick = "";
        SharedPreferences sp = getSharedPreferences(SP, MODE_PRIVATE);
        boolean serverOk = sp.getBoolean("server_ok", false);
        try {
            String ck = CookieManager.getInstance().getCookie("https://www.douyin.com");
            if (ck != null) logged = ck.contains("sessionid=") || ck.contains("sid_tt=");
            if (logged) nick = sp.getString("nick", "");
        } catch (Exception ignored) {
        }
        if (logged) {
            drawLoginPill(true, false, nick);
        } else if (serverOk) {
            drawLoginPill(true, false, sp.getString("nick", ""));
        } else {
            // 还没确认过：先显示在确认，不要先闪「未登录」
            drawLoginPill(false, true, "");
        }
        if (!logged) checkServerLogin();
    }

    /** 本地没 cookie 不代表用不了：数据都走 NAS 中继，服务端登录态才是关键 */
    private void checkServerLogin() {
        new Thread(new Runnable() {
            public void run() {
                String body = null;
                for (int attempt = 0; attempt < 3 && body == null; attempt++) {
                    try {
                        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                                new java.net.URL("http://192.168.2.70:8930/login/state").openConnection();
                        c.setConnectTimeout(8000);
                        c.setReadTimeout(12000);
                        c.setUseCaches(false);
                        java.io.InputStream in = c.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        in.close();
                        body = new String(bo.toByteArray(), "UTF-8");
                    } catch (Exception e) {
                        android.util.Log.i("DouyinTV", "serverlogin err" + attempt + "=" + e);
                        try { Thread.sleep(1200); } catch (Exception ignored) {}
                    }
                }
                android.util.Log.i("DouyinTV", "serverlogin body=" + body);
                if (body == null) {
                    // 之前确认过就保持已登录，不要因为一次超时翻成未登录
                    final boolean keep = getSharedPreferences(SP, MODE_PRIVATE).getBoolean("server_ok", false);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (keep) drawLoginPill(true, false, "");
                            // 未确认过的保持「正在确认」即可，不写死未登录
                        }
                    });
                    return;
                }
                boolean ok = false;
                try {
                    org.json.JSONObject o = new org.json.JSONObject(body);
                    int ck = o.optInt("cookies", 0);
                    String src = o.optString("src", "");
                    ok = ck > 0 || "file".equals(src) || o.optBoolean("ok");
                } catch (Exception ignored) {
                }
                android.util.Log.i("DouyinTV", "serverlogin ok=" + ok);
                if (!ok) {
                    // 服务端明确说没登录
                    getSharedPreferences(SP, MODE_PRIVATE).edit().putBoolean("server_ok", false).apply();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            GradientDrawable g = new GradientDrawable();
                            g.setCornerRadius(dp(14));
                            g.setColor(Color.parseColor("#241A12"));
                            g.setStroke(dp(1), Color.parseColor("#6B4A2F"));
                            statusView.setText("● 未登录 · 去「账号」扫码");
                            statusView.setTextColor(Color.parseColor("#FFB74D"));
                            statusView.setBackground(g);
                            if (accountSub != null) accountSub.setText("扫码登录");
                        }
                    });
                    return;
                }
                getSharedPreferences(SP, MODE_PRIVATE).edit().putBoolean("server_ok", true).apply();
                runOnUiThread(new Runnable() {
                    public void run() {
                        drawLoginPill(true, false, "");
                        statusView.setText("● 已登录 · 服务器账号");
                        if (accountSub != null) accountSub.setText("已登录");
                    }
                });
            }
        }).start();
    }
}