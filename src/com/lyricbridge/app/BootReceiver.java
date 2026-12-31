package com.lyricbridge.app;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.notification.NotificationListenerService;
import android.util.Log;

/** После перезагрузки просим систему заново привязать уже разрешённый слушатель. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context c, Intent intent) {
        boolean access = ShizukuHelper.notificationAccessEnabled(c);
        Log.i("LyricBridge", "BOOT " + (intent == null ? "?" : intent.getAction())
                + " access=" + access);
        if (!access) {
            return;
        }
        final PendingResult pending = goAsync();
        boolean bindWithShizuku = ShizukuHelper.available() && ShizukuHelper.hasPermission();
        try {
            NotificationListenerService.requestRebind(
                    new ComponentName(c, MediaListener.class));
            Log.i("LyricBridge", "BOOT requestRebind sent");
        } catch (Throwable ignored) {
        }
        // Если Shizuku уже доступен, повторная привязка через него не меняет
        // разрешение (оно проверено выше) и помогает ColorOS поднять listener.
        if (bindWithShizuku) {
            Log.i("LyricBridge", "BOOT shizuku available, binding");
            final Context app = c.getApplicationContext();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ShizukuHelper.bindSelf(app);
                    } finally {
                        pending.finish();
                    }
                }
            }, "boot-shizuku-bind").start();
        } else {
            pending.finish();
        }
    }
}
