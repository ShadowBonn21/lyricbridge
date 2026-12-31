package com.lyricbridge.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Прозрачный экран-переходник: по нему открывается карточка музыки в системе,
 * а он сразу запускает настоящее приложение плеера.
 */
public class OpenPlayerActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!MediaListener.openPlayer(this)) {
            // Плеер не найден — открываем настройки приложения.
            try {
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (Throwable ignored) {
            }
        }
        finish();
    }
}
