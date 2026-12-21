package com.clawton.douyintv;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;

/** 让本 App 固定按 240dpi 渲染，不受系统全局密度（当贝桌面用 360）影响 */
public class BaseActivity extends Activity {
    @Override
    protected void attachBaseContext(Context newBase) {
        Configuration cfg = new Configuration();
        cfg.setTo(newBase.getResources().getConfiguration());
        cfg.densityDpi = 240;
        super.attachBaseContext(newBase.createConfigurationContext(cfg));
    }
}
