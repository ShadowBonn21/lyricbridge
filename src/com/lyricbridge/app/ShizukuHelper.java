package com.lyricbridge.app;

import android.content.Context;
import android.content.pm.PackageManager;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuProvider;

/**
 * Работа с Shizuku: даёт ADB-права, чтобы приложение само привязывало свой
 * слушатель уведомлений через `cmd notification allow_listener`.
 */
public final class ShizukuHelper {

    public static final int REQUEST_CODE = 4213;
    private static long lastRequestAt;

    private ShizukuHelper() {
    }

    /**
     * Инициализация: если процесс запустился раньше Shizuku, binder не приходит
     * сам — его нужно запросить у провайдера вручную.
     */
    public static void init(Context c) {
        try {
            ShizukuProvider.enableMultiProcessSupport(false);
        } catch (Throwable ignored) {
        }
        requestBinder(c);
    }

    public static void requestBinder(Context c) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRequestAt < 1500) {
            return;
        }
        lastRequestAt = now;
        try {
            ShizukuProvider.requestBinderForNonProviderProcess(c);
        } catch (Throwable ignored) {
        }
    }

    public static boolean available() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission() {
        try {
            if (Shizuku.isPreV11()) {
                return true;
            }
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission() {
        try {
            Shizuku.requestPermission(REQUEST_CODE);
        } catch (Throwable ignored) {
        }
    }

    public static void addListener(Shizuku.OnRequestPermissionResultListener l) {
        try {
            Shizuku.addRequestPermissionResultListener(l);
        } catch (Throwable ignored) {
        }
    }

    /** Выполняет shell-команду через Shizuku и возвращает вывод. */
    public static String run(String command) {
        try {
            Process p = Shizuku.newProcess(new String[]{"sh", "-c", command}, null, null);
            java.io.InputStream in = p.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            p.waitFor();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "error: " + t;
        }
    }

    /** Привязывает наш слушатель уведомлений от имени shell. */
    public static boolean bindSelf(Context c) {
        String comp = c.getPackageName() + "/com.lyricbridge.app.MediaListener";
        String out = run("cmd notification allow_listener " + comp);
        return !out.toLowerCase().contains("error");
    }
}
