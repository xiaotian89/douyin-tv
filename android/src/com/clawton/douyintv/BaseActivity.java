package com.clawton.douyintv;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;

import java.io.File;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 让本 App 固定按 240dpi 渲染，不受系统全局密度（当贝桌面用 360）影响 */
public class BaseActivity extends Activity {
    private static boolean crashHooked = false;
    private static Context appCtx = null;

    private static synchronized void hookCrash() {
        if (crashHooked) return;
        crashHooked = true;
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    File dir = (appCtx != null) ? appCtx.getFilesDir() : new File("/data/local/tmp");
                    File f = new File(dir, "crash.txt");
                    PrintWriter pw = new PrintWriter(f, "UTF-8");
                    pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                            + " thread=" + t.getName());
                    e.printStackTrace(pw);
                    pw.close();
                } catch (Throwable ignored) {
                }
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        try {
            if (appCtx == null) appCtx = newBase.getApplicationContext();
            hookCrash();
        } catch (Throwable ignored) {
        }
        Configuration cfg = new Configuration();
        cfg.setTo(newBase.getResources().getConfiguration());
        cfg.densityDpi = 240;
        super.attachBaseContext(newBase.createConfigurationContext(cfg));
    }
}
