package com.clawton.douyintv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机自启：系统启动完成后在后台预热首页（不弹界面）。
 * 兼容部分盒子发的是 QUICKBOOT_POWERON 而不是标准 BOOT_COMPLETED。
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent it) {
        String a = it == null ? "" : String.valueOf(it.getAction());
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(a)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);
        if (!boot) return;
        try {
            // 开机只做「后台预热」：拉起首页并立刻退回后台，不弹任何界面
            // （以前直接拉 LiveGridActivity，开机就跳出直播列表占屏）
            Intent i = new Intent(c, HomeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            i.putExtra("boot_silent", true);
            c.startActivity(i);
        } catch (Exception ignored) {
        }
    }
}
