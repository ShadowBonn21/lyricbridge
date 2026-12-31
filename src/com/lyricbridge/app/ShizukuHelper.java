package com.lyricbridge.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.ComponentName;
import android.provider.Settings;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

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

    public static void removeListener(Shizuku.OnRequestPermissionResultListener l) {
        try {
            Shizuku.removeRequestPermissionResultListener(l);
        } catch (Throwable ignored) {
        }
    }

    public static void addBinderReceivedListener(Shizuku.OnBinderReceivedListener l) {
        try {
            Shizuku.addBinderReceivedListener(l);
        } catch (Throwable ignored) {
        }
    }

    public static void removeBinderReceivedListener(Shizuku.OnBinderReceivedListener l) {
        try {
            Shizuku.removeBinderReceivedListener(l);
        } catch (Throwable ignored) {
        }
    }

    public static void addBinderDeadListener(Shizuku.OnBinderDeadListener l) {
        try {
            Shizuku.addBinderDeadListener(l);
        } catch (Throwable ignored) {
        }
    }

    public static void removeBinderDeadListener(Shizuku.OnBinderDeadListener l) {
        try {
            Shizuku.removeBinderDeadListener(l);
        } catch (Throwable ignored) {
        }
    }

    /** Проверяет фактическую запись в настройках, а не только текст команды. */
    public static boolean notificationAccessEnabled(Context c) {
        try {
            String flat = Settings.Secure.getString(c.getContentResolver(),
                    "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) {
                return false;
            }
            ComponentName want = new ComponentName(c, MediaListener.class);
            for (String part : flat.split(":")) {
                ComponentName got = ComponentName.unflattenFromString(part);
                if (want.equals(got)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Выполняет shell-команду через Shizuku и возвращает вывод. */
    public static String run(String command) {
        Process p = null;
        try {
            p = Shizuku.newProcess(new String[]{"sh", "-c", command}, null, null);
            final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            final java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
            final java.io.InputStream stdout = p.getInputStream();
            final java.io.InputStream stderr = p.getErrorStream();
            Thread tOut = new Thread(new Runnable() {
                @Override
                public void run() {
                    copyStream(stdout, out);
                }
            });
            Thread tErr = new Thread(new Runnable() {
                @Override
                public void run() {
                    copyStream(stderr, err);
                }
            });
            tOut.start();
            tErr.start();
            boolean finished = p.waitFor(15, TimeUnit.SECONDS);
            if (!finished) {
                p.destroy();
                return "error: timeout";
            }
            tOut.join(1000);
            tErr.join(1000);
            String so = new String(out.toByteArray(), "UTF-8").trim();
            String se = new String(err.toByteArray(), "UTF-8").trim();
            return (se + " " + so).trim();
        } catch (Throwable t) {
            return "error: " + t;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void copyStream(java.io.InputStream in, java.io.ByteArrayOutputStream out) {
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() > 256 * 1024) {
                    break;
                }
                out.write(buf, 0, n);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Привязывает наш слушатель уведомлений от имени shell. */
    public static boolean bindSelf(Context c) {
        String comp = c.getPackageName() + "/com.lyricbridge.app.MediaListener";
        String out = run("cmd notification allow_listener " + comp);
        return notificationAccessEnabled(c)
                && !out.toLowerCase(Locale.ROOT).contains("error");
    }
}
