package com.lyricbridge.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** Приёмник media-кнопок для proxy-сессии; пересылает их реальному плееру. */
public class ProxyButtonReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        KeyEvent event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
            return;
        }
        MediaListener listener = MediaListener.getInstance();
        if (listener != null) {
            listener.handleHardwareKey(event.getKeyCode());
        }
    }
}
