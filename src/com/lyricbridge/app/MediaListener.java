package com.lyricbridge.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Слушает активные MediaSession любых плееров (Tidal, Spotify, локальные, стриминги)
 * и показывает текущую строку текста в уведомлении на экране блокировки.
 */
public class MediaListener extends NotificationListenerService
        implements MediaSessionManager.OnActiveSessionsChangedListener {

    private static final String TAG = "LyricBridge";
    /** Пауза перед служебной строкой-названием: ColorOS реагирует на смену строки. */
    private static final long TITLE_TRIGGER_MS = 800L;
    /** true, когда служба реально подключена системой (для статуса в UI). */
    public static volatile boolean connected;
    public static volatile String snapArtist = "";
    public static volatile String snapTitle = "";
    public static volatile long snapDurSec;
    public static volatile String snapPackage = "";
    public static volatile long snapPosMs;
    public static volatile long snapWallMs;
    public static volatile boolean snapPlaying;
    public static volatile android.graphics.Bitmap snapArt;
    private static volatile MediaListener instance;
    private volatile String lastSessionLrc;

    /** Принудительно перечитать текст (после выбора в интерфейсе). */
    public static void reload() {
        MediaListener l = instance;
        if (l != null) {
            MediaController before = l.controller;
            // Исключения и порядок провайдеров меняются на лету: сначала
            // переоцениваем активные сессии, затем перечитываем текст только
            // если выбранный плеер остался прежним. Если он сменился,
            // onActiveSessionsChanged уже запустил загрузку для нового трека.
            l.recheckSessions();
            if (l.controller != null && l.controller == before) {
                l.restartAsNewSong();
            }
        }
    }

    static MediaListener getInstance() {
        return instance;
    }

    /** Media-кнопки, пришедшие в proxy-сессию, пересылаем настоящему плееру. */
    void handleHardwareKey(int keyCode) {
        if (controller == null) {
            return;
        }
        switch (keyCode) {
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY:
                fwd(0);
                break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PAUSE:
            case android.view.KeyEvent.KEYCODE_MEDIA_STOP:
                fwd(1);
                break;
            case android.view.KeyEvent.KEYCODE_MEDIA_NEXT:
                fwd(2);
                break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                fwd(3);
                break;
            case android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case android.view.KeyEvent.KEYCODE_HEADSETHOOK: {
                PlaybackState st = controller.getPlaybackState();
                fwd(st != null && st.getState() == PlaybackState.STATE_PLAYING ? 1 : 0);
                break;
            }
            default:
                break;
        }
    }
    private static final String CHANNEL_ID = "lyrics";
    private static final int NOTIF_ID = 42;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private MediaSessionManager sessionManager;
    private MediaController controller;
    private MediaController.Callback controllerCallback;
    private boolean sessionsListenerAdded;

    /** Прокси-сессия: публикует наш текст в том же формате, что QQ Music (ucar.*). */
    private MediaSession proxy;
    private volatile String lrcRaw;
    private volatile String artUri = "";
    private volatile android.graphics.Bitmap artBitmap;
    private volatile String artLoadedFor = "";
    private volatile String artLoadingFor = "";
    private volatile long artFailUntil;
    private volatile int artGen;
    private volatile long durMs;
    private android.media.AudioTrack silentTrack;
    private volatile boolean silentRunning;
    private volatile int silentGen;
    private android.media.AudioManager audioManager;
    private boolean proxyPublished;
    private boolean proxyActive;
    private String lastMetaSig = "";
    private int lastPushState = -1;
    private long lastPushPos = -1;
    private float lastPushSpeed;
    private volatile boolean forcePush;
    private long lastPushWallMs;
    private int jumpGen;
    private int idleTicks;
    private int tickCount;
    /** Счётчик смены обложки: без него sig не менялся при новой картинке того же трека. */
    private int artSeq;
    /** Удерживаем позицию после seek, пока плеер не догонит. */
    private volatile long seekPos = -1;
    private volatile long seekUntil;

    private volatile List<Lrc.Line> lines;
    private volatile String trackKey = "";
    private volatile String title = "";
    private volatile String artist = "";
    private volatile String status = "";
    private volatile boolean posted = false;

    private int lastIndex = Integer.MIN_VALUE;
    private int publishSeq;
    private int lyricsRev;
    private boolean realLyrics;
    /** Последние отправленные метаданные — для мягкого переподтверждения карточки. */
    private volatile MediaMetadata lastProxyMetadata;

    /** Принудительная переопубликация: заставляет SystemUI перечитать текст. */
    private final Runnable invalidate = new Runnable() {
        @Override
        public void run() {
            lastMetaSig = "";
            forcePush = true;
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                tickCount++;
                // Некоторые плееры (в том числе Tidal) пересоздают MediaSession
                // на каждом треке и не всегда присылают надёжный
                // onSessionDestroyed. Раз в две секунды сверяем список сессий.
                if (tickCount % 5 == 0) {
                    recheckSessions();
                }
                // Если плеер не найден — периодически перепривязываем
                // слушатель. Без этого после холодного старта приложение
                // оставалось «мёртвым» до очистки данных.
                if (controller == null) {
                    idleTicks++;
                    if (idleTicks % 15 == 0) {
                        bindSessions();
                    }
                } else {
                    idleTicks = 0;
                }
                refresh();
            } catch (Throwable t) {
                Log.w(TAG, "ticker", t);
            }
            handler.postDelayed(this, 400);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "service onCreate, pkg=" + getPackageName());
        instance = this;
        try {
            // Не выдаём доступ заново после того, как пользователь его отозвал.
            // Если доступ всё ещё включён (например, после перезагрузки),
            // Shizuku помогает системе заново привязать уже разрешённый listener.
            if (ShizukuHelper.notificationAccessEnabled(this)
                    && ShizukuHelper.available() && ShizukuHelper.hasPermission()) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        ShizukuHelper.bindSelf(MediaListener.this);
                    }
                }, "shizuku-bind").start();
            }
        } catch (Throwable ignored) {
        }
        createChannel();
        bindSessions();
        handler.postDelayed(ticker, 300);
    }

    private void bindSessions() {
        try {
            ComponentName cn = new ComponentName(this, MediaListener.class);
            if (sessionManager == null) {
                sessionManager = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            }
            if (sessionManager == null) {
                return;
            }
            if (!sessionsListenerAdded) {
                sessionManager.addOnActiveSessionsChangedListener(this, cn);
                sessionsListenerAdded = true;
            }
            List<MediaController> list = sessionManager.getActiveSessions(cn);
            Log.i(TAG, "bindSessions ok, sessions=" + (list == null ? -1 : list.size()));
            onActiveSessionsChanged(list);
        } catch (Throwable t) {
            Log.w(TAG, "bindSessions: нет доступа к уведомлениям?", t);
        }
    }

    /**
     * Сверяет активные сессии без повторной регистрации слушателя.
     * Нужна для плееров, создающих новую MediaSession на каждый трек, и для
     * немедленного применения списка исключённых приложений.
     */
    private void recheckSessions() {
        try {
            if (sessionManager == null) {
                return;
            }
            List<MediaController> list =
                    sessionManager.getActiveSessions(new ComponentName(this, MediaListener.class));
            onActiveSessionsChanged(list);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Если пользователь смахнул наше уведомление, SystemUI перестаёт считать
     * сессию «медийной» и текст пропадает. Ловим это и публикуем заново.
     */
    @Override
    public void onNotificationRemoved(android.service.notification.StatusBarNotification sbn) {
        try {
            if (sbn != null && getPackageName().equals(sbn.getPackageName())
                    && sbn.getId() == NOTIF_ID) {
                posted = false;
                lastIndex = Integer.MIN_VALUE;
                lastMetaSig = "";
                Log.i(TAG, "notification removed -> will repost");
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        bindSessions();
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        if (sessionManager != null && sessionsListenerAdded) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(this);
            } catch (Throwable ignored) {
            }
        }
        sessionsListenerAdded = false;
        detachCurrent(true);
        super.onListenerDisconnected();
    }

    @Override
    public void onActiveSessionsChanged(List<MediaController> controllers) {
        MediaController picked = pickController(controllers);
        if (picked == null) {
            if (controller != null) {
                detachCurrent(true);
            }
            return;
        }
        // Та же сессия, но новый объект контроллера — оставляем прежний,
        // чтобы не перерегистрировать колбэки на каждом опросе.
        if (controller != null) {
            try {
                if (picked.getSessionToken().equals(controller.getSessionToken())
                        && picked.getPackageName().equals(controller.getPackageName())) {
                    return;
                }
            } catch (Throwable ignored) {
            }
            // Переключаемся без промежуточного «нет трека», чтобы не гасить
            // панель на мгновение между двумя плеерами.
            detachCurrent(false);
        }
        controller = picked;
        snapPackage = picked.getPackageName();
        Store.markRecent(this, snapPackage);
        final MediaSession.Token token;
        final String pkg = picked.getPackageName();
        try {
            token = picked.getSessionToken();
        } catch (Throwable t) {
            detachCurrent(true);
            return;
        }
        MediaController.Callback cb = new MediaController.Callback() {
            @Override
            public void onMetadataChanged(MediaMetadata metadata) {
                if (isCurrentController(token, pkg)) {
                    onTrack(metadata);
                }
            }

            @Override
            public void onPlaybackStateChanged(PlaybackState state) {
                if (!isCurrentController(token, pkg) || state == null
                        || state.getState() != PlaybackState.STATE_PLAYING) {
                    return;
                }
                // После смены трека плеер ещё несколько раз присылает
                // PlaybackState (BUFFERING → PLAYING, обновление позиции).
                // Каждый такой апдейт поднимает его сессию выше нашей в
                // MediaSessionStack, и ColorOS переключает карточку на плеер:
                // название на локскрине исчезает до первого куплета.
                // Пока идёт вступление, переподтверждаем карточку ТЕМИ ЖЕ
                // метаданными (без нового songId). SystemUI не перезагружает
                // LRC заново и не моргает, но наша сессия снова становится
                // актуальной после обновления плеера.
                boolean titlePhase;
                synchronized (MediaListener.this) {
                    titlePhase = isTitlePhaseLocked();
                }
                MediaMetadata same = lastProxyMetadata;
                if (titlePhase && same != null && proxy != null) {
                    try {
                        proxy.setMetadata(same);
                    } catch (Throwable ignored) {
                    }
                }
            }

            @Override
            public void onSessionDestroyed() {
                // У каждого контроллера свой callback: запоздалое событие
                // старой сессии не должно сбрасывать уже выбранную новую.
                if (isCurrentController(token, pkg)) {
                    detachCurrent(true);
                    recheckSessions();
                }
            }
        };
        controllerCallback = cb;
        picked.registerCallback(cb, handler);
        onTrack(picked.getMetadata());
    }

    /** true, пока текущая строка LRC — служебное название до первого куплета. */
    private boolean isTitlePhaseLocked() {
        if (title == null || title.isEmpty()) {
            return false;
        }
        List<Lrc.Line> cur = lines;
        if (cur == null || cur.isEmpty()) {
            return true;
        }
        int titleLines = 0;
        while (titleLines < cur.size() && cur.get(titleLines).text.equals(title)) {
            titleLines++;
        }
        int idx = Lrc.indexAt(cur, snapPosMs);
        return idx < titleLines;
    }

    /** Выбирает играющего кандидата; при равенстве оставляет текущий плеер. */
    private MediaController pickController(List<MediaController> controllers) {
        if (controllers == null) {
            return null;
        }
        String self = getPackageName();
        java.util.Set<String> excluded = Store.excluded(this);
        MediaController currentValid = null;
        MediaController currentPlaying = null;
        MediaController anyPlaying = null;
        MediaController fallback = null;
        for (MediaController c : controllers) {
            if (c == null) {
                continue;
            }
            String pkg;
            try {
                pkg = c.getPackageName();
                if (self.equals(pkg) || excluded.contains(pkg) || c.getMetadata() == null) {
                    continue;
                }
                if (controller != null && c.getSessionToken().equals(controller.getSessionToken())) {
                    currentValid = c;
                }
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    if (currentValid == c) {
                        currentPlaying = c;
                    }
                    if (anyPlaying == null) {
                        anyPlaying = c;
                    }
                }
            } catch (Throwable ignored) {
                continue;
            }
            if (fallback == null) {
                fallback = c;
            }
        }
        // При равенстве (оба плеера играют) оставляем текущий, чтобы не
        // переключаться туда-сюда каждые две секунды. Но если текущий на
        // паузе, а другой играет — переходим на играющий.
        if (currentPlaying != null) {
            return currentPlaying;
        }
        if (anyPlaying != null) {
            return anyPlaying;
        }
        return currentValid != null ? currentValid : fallback;
    }

    private boolean isCurrentController(MediaSession.Token token, String pkg) {
        MediaController c = controller;
        if (c == null) {
            return false;
        }
        try {
            return token.equals(c.getSessionToken()) && pkg.equals(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Снимает текущий controller и всё, что могло остаться от его трека. */
    private void detachCurrent(boolean notifyIdle) {
        MediaController old = controller;
        MediaController.Callback oldCb = controllerCallback;
        controller = null;
        controllerCallback = null;
        if (old != null && oldCb != null) {
            try {
                old.unregisterCallback(oldCb);
            } catch (Throwable ignored) {
            }
        }
        clearSessionState();
        if (notifyIdle) {
            postNotification(null);
            lastIndex = -1;
            posted = true;
        }
    }

    /** Полный сброс состояния без утечки старого текста/обложки в proxy. */
    private void clearSessionState() {
        synchronized (this) {
            fetchGen++;
            lines = null;
            lrcRaw = null;
            lyricsRev++;
            realLyrics = false;
            lastIndex = Integer.MIN_VALUE;
            lastMetaSig = "";
            lastProxyMetadata = null;
            jumpGen = 0;
            forcePush = false;
            title = "";
            artist = "";
            trackKey = "";
            durMs = 0;
            lastSessionLrc = null;
            status = "Плеер не найден";
            lastPushState = -1;
            lastPushPos = -1;
            lastPushSpeed = 0f;
            lastPushWallMs = 0;
            seekPos = -1;
            seekUntil = 0;
            artBitmap = null;
            artUri = "";
            artLoadedFor = "";
            artLoadingFor = "";
            artFailUntil = 0;
            artSeq++;
            artGen++;
            snapArtist = "";
            snapTitle = "";
            snapDurSec = 0;
            snapPackage = "";
            snapPosMs = 0;
            snapWallMs = SystemClock.elapsedRealtime();
            snapPlaying = false;
            snapArt = null;
        }
        stopSilentAudio();
        deactivateProxy();
    }

    private void onTrack(MediaMetadata md) {
        if (md == null) {
            return;
        }
        dumpMetadata(md);
        String t = str(md, MediaMetadata.METADATA_KEY_TITLE);
        String a = str(md, MediaMetadata.METADATA_KEY_ARTIST);
        if (a.isEmpty()) {
            a = str(md, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        }
        long durLocal = md.getLong(MediaMetadata.METADATA_KEY_DURATION);

        String key = a + "\u0000" + t;
        String uri = str(md, MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
        if (uri.isEmpty()) {
            uri = str(md, MediaMetadata.METADATA_KEY_ART_URI);
        }
        android.graphics.Bitmap bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bmp == null) {
            bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        }
        String fromPlayer = sessionLyrics(md);
        boolean newTrack;
        synchronized (this) {
            newTrack = !key.equals(trackKey);
            if (newTrack) {
                trackKey = key;
                title = t;
                artist = a;
                durMs = Math.max(0, durLocal);
                lastSessionLrc = fromPlayer;
                // Смена трека: заставляем заново опубликовать PlaybackState,
                // иначе прогресс и строка текста остаются от предыдущего.
                lastPushState = -1;
                lastPushPos = -1;
                lastPushSpeed = 0f;
                lastPushWallMs = 0;
                seekPos = -1;
                seekUntil = 0;
                lines = null;
                lrcRaw = null;
                lastIndex = Integer.MIN_VALUE;
                lastMetaSig = "";
                lastProxyMetadata = null;
                lyricsRev++;
                realLyrics = false;
                artBitmap = null;
                artUri = uri;
                artLoadedFor = "";
                artLoadingFor = "";
                artFailUntil = 0;
                artGen++;
                artSeq++;
                if (bmp != null) {
                    artBitmap = bmp;
                    artLoadedFor = uri;
                    artSeq++;
                }
                snapArtist = a;
                snapTitle = t;
                snapDurSec = durMs / 1000L;
                snapPosMs = 0;
                snapWallMs = SystemClock.elapsedRealtime();
                snapPlaying = false;
                snapArt = null;
                status = "Ищу текст: " + (t.isEmpty() ? "?" : t);
                // Заглушка с названием: панель появляется сразу и не гаснет,
                // пока грузится настоящий текст.
                if (!t.isEmpty()) {
                    String stub = "[00:00.00]" + t;
                    List<Lrc.Line> stubLines = Lrc.parse(stub);
                    if (!stubLines.isEmpty()) {
                        lines = stubLines;
                        lrcRaw = stub;
                        lyricsRev++;
                    }
                }
                // Синхронно пробуем кэш, чтобы текст появился с первого кадра.
                try {
                    String cached = readCache(a, t);
                    if (cached != null) {
                        applyLyricsForDisplayLocked(cached, t);
                        realLyrics = true;
                        status = "";
                        forcePush = true;
                    }
                } catch (Throwable ignored) {
                }
                fetchLyrics(a, t, durMs / 1000L, fromPlayer, key);
                scheduleTitleLine(key, t);
            } else {
                // Метаданные того же трека нередко приходят несколькими
                // порциями: сначала title/artist, затем обложка, длительность
                // или текст от плеера. Их нельзя выбрасывать ранним return.
                boolean changed = false;
                if (durLocal > 0 && durLocal != durMs) {
                    durMs = durLocal;
                    snapDurSec = durMs / 1000L;
                    changed = true;
                    if (!realLyrics) {
                        fetchLyrics(a, t, snapDurSec, lastSessionLrc, key);
                    }
                }
                if (fromPlayer != null && !fromPlayer.equals(lastSessionLrc)) {
                    lastSessionLrc = fromPlayer;
                    fetchLyrics(a, t, durMs / 1000L, fromPlayer, key);
                    changed = true;
                }
                if (!uri.equals(artUri)) {
                    artUri = uri;
                    if (bmp == null) {
                        artBitmap = null;
                        artLoadedFor = "";
                    }
                    artLoadingFor = "";
                    artFailUntil = 0;
                    artGen++;
                    artSeq++;
                    changed = true;
                }
                if (bmp != null && bmp != artBitmap) {
                    artBitmap = bmp;
                    artLoadedFor = uri;
                    artLoadingFor = "";
                    artGen++;
                    artSeq++;
                    changed = true;
                }
                if (changed) {
                    forcePush = true;
                    lastMetaSig = "";
                }
            }
        }
    }

    /**
     * Через 800 мс после старта трека публикуем строку с названием как
     * текущую строку текста. ColorOS рисует панель по факту смены строки —
     * без этого она появляется только на первом куплете.
     */
    private void scheduleTitleLine(final String key, final String ttl) {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                synchronized (MediaListener.this) {
                    if (!key.equals(trackKey)) {
                        return;
                    }
                    if (realLyrics) {
                        // Настоящий LRC уже есть. Переопубликовываем метаданные
                        // в 800 мс, пока на экране всё ещё название, чтобы
                        // ColorOS гарантированно нарисовал панель. Сам LRC и
                        // его таймкоды при этом не меняются.
                        int idx = Lrc.indexAt(lines, snapPosMs);
                        boolean titleOnly = idx < 0
                                || (lines != null && idx < lines.size()
                                && lines.get(idx).text.equals(ttl));
                        if (!titleOnly) {
                            return; // уже начался настоящий текст
                        }
                    } else {
                        String stub = Lrc.timeTag(TITLE_TRIGGER_MS) + ttl;
                        List<Lrc.Line> parsed = Lrc.parse(stub);
                        if (parsed.isEmpty()) {
                            return;
                        }
                        lines = parsed;
                        lrcRaw = stub;
                    }
                    lyricsRev++;
                    lastIndex = Integer.MIN_VALUE;
                    lastMetaSig = "";
                    forcePush = true;
                    Log.i(TAG, realLyrics ? "title line republished" : "title line published");
                }
            }
        }, TITLE_TRIGGER_MS);
    }

    private int fetchGen;

    /** Загружает текст трека: кэш -> сеть -> публикация. */
    private void fetchLyrics(final String fa, final String ft, final long fsec,
                             final String session, final String wantKey) {
        final int myGen;
        synchronized (this) {
            myGen = ++fetchGen;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 1) закреплённый пользователем текст, 2) текст из плеера,
                // 3) кэш, 4) провайдеры по порядку.
                String raw = Store.assigned(MediaListener.this, fa, ft);
                if (Lrc.parse(raw).isEmpty()) {
                    raw = null;
                }
                boolean cacheable = false;
                if (raw == null && !Lrc.parse(session).isEmpty()) {
                    raw = session;
                    cacheable = true;
                }
                if (raw == null) {
                    raw = readCache(fa, ft);
                }
                if (raw == null) {
                    String fromProviders = Providers.resolve(MediaListener.this, fa, ft, fsec, null);
                    if (!Lrc.parse(fromProviders).isEmpty()) {
                        raw = fromProviders;
                        cacheable = true;
                    }
                }
                if (cacheable && raw != null) {
                    writeCache(fa, ft, raw);
                }
                List<Lrc.Line> parsed = new ArrayList<>();
                String displayRaw = null;
                if (!Lrc.parse(raw).isEmpty()) {
                    displayRaw = normalizedForDisplay(raw, ft, parsed);
                }
                synchronized (MediaListener.this) {
                    if (myGen != fetchGen || !wantKey.equals(trackKey)) {
                        return;
                    }
                    lastIndex = Integer.MIN_VALUE;
                    lastMetaSig = "";
                    realLyrics = !parsed.isEmpty();
                    if (parsed.isEmpty() && !ft.isEmpty()) {
                        // Текст не нашёлся: оставляем строку с названием,
                        // иначе панель гаснет и больше не появляется.
                        String stub = "[00:00.00]" + ft;
                        List<Lrc.Line> stubParsed = Lrc.parse(stub);
                        lines = stubParsed.isEmpty() ? null : stubParsed;
                        lrcRaw = stubParsed.isEmpty() ? null : stub;
                        status = "\u0422\u0435\u043a\u0441\u0442 \u043d\u0435 \u043d\u0430\u0439\u0434\u0435\u043d";
                    } else {
                        lines = parsed.isEmpty() ? null : parsed;
                        lrcRaw = parsed.isEmpty() ? null : displayRaw;
                        status = parsed.isEmpty() ? "\u0422\u0435\u043a\u0441\u0442 \u043d\u0435 \u043d\u0430\u0439\u0434\u0435\u043d" : "";
                    }
                    lyricsRev++;
                    forcePush = true;
                }
            }
        }, "lyrics-fetch").start();
    }

    /**
     * До старта настоящего текста показываем название песни на 00:00.00.
     * Первую строку заранее не дублируем: все строки LRC остаются на своих
     * оригинальных таймкодах. ColorOS при индексе 0 показывает название —
     * именно это и нужно до начала вокала.
     */
    static String normalizedForDisplay(String raw, String ttl, List<Lrc.Line> out) {
        List<Lrc.Line> parsed = Lrc.parse(raw);
        if (parsed.isEmpty()) {
            return null;
        }
        String title = ttl == null ? "" : ttl.trim();
        if (title.isEmpty()) {
            out.addAll(parsed);
            return raw;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[00:00.00]").append(title).append('\n');
        if (parsed.get(0).timeMs > TITLE_TRIGGER_MS) {
            // Повторяем ИМЕННО НАЗВАНИЕ на 800 мс: ColorOS рисует панель
            // после смены строки. Это не дубликат первой строки песни —
            // до 00:00.80 на экране по-прежнему только название.
            sb.append(Lrc.timeTag(TITLE_TRIGGER_MS)).append(title).append('\n');
        }
        for (Lrc.Line ln : parsed) {
            sb.append(Lrc.timeTag(ln.timeMs)).append(ln.text).append('\n');
        }
        out.addAll(Lrc.parse(sb.toString()));
        return sb.toString();
    }

    private void applyLyricsForDisplayLocked(String raw, String ttl) {
        List<Lrc.Line> parsed = new ArrayList<>();
        String display = normalizedForDisplay(raw, ttl, parsed);
        if (display == null || parsed.isEmpty()) {
            return;
        }
        lines = parsed;
        lrcRaw = display;
        lyricsRev++;
        lastIndex = Integer.MIN_VALUE;
        lastMetaSig = "";
    }

    /**
     * Перезапуск трека кнопкой "предыдущий": ведём себя ровно как при смене
     * песни - сбрасываем текст, заново берём его из кэша и переопубликовываем
     * метаданные с новым поколением.
     */
    private void restartAsNewSong() {
        synchronized (this) {
            if (controller == null) {
                return;
            }
            lines = null;
            lrcRaw = null;
            lyricsRev++;
            realLyrics = false;
            lastIndex = Integer.MIN_VALUE;
            lastMetaSig = "";
            lastProxyMetadata = null;
            lastPushState = -1;
            lastPushPos = -1;
            lastPushSpeed = 0f;
            lastPushWallMs = 0;
            seekPos = -1;
            seekUntil = 0;
            jumpGen++;
            forcePush = true;
            if (!title.isEmpty()) {
                String stub = "[00:00.00]" + title;
                List<Lrc.Line> stubParsed = Lrc.parse(stub);
                if (!stubParsed.isEmpty()) {
                    lines = stubParsed;
                    lrcRaw = stub;
                    lyricsRev++;
                }
            }
            fetchLyrics(artist, title, durMs > 0 ? durMs / 1000L : 0L, lastSessionLrc, trackKey);
            scheduleTitleLine(trackKey, title);
        }
    }

    /** Диагностика: печатает все ключи метаданных в logcat - так видно протокол плеера. */
    private static void dumpMetadata(MediaMetadata md) {
        try {
            for (String k : md.keySet()) {
                Object text = md.getText(k);
                Object str = null;
                try {
                    str = md.getString(k);
                } catch (Throwable ignored) {
                }
                Log.i(TAG, "MDKEY " + k + " => text=" + String.valueOf(text)
                        + " str=" + String.valueOf(str));
            }
            Log.i(TAG, "MDDESC => " + String.valueOf(md.getDescription()));
        } catch (Throwable t) {
            Log.w(TAG, "dumpMetadata", t);
        }
    }

    /** Текст, который плеер положил в метаданные (LYRICS_WHOLE или lyricInfo). */
    private static String sessionLyrics(MediaMetadata md) {
        String whole = str(md, "ucar.media.metadata.LYRICS_WHOLE");
        if (!whole.isEmpty()) {
            return whole;
        }
        String info = str(md, "lyricInfo");
        if (!info.isEmpty()) {
            String lyr = LyricsApi.jsonString(info, "lyric");
            if (lyr != null && !lyr.trim().isEmpty()) {
                return lyr;
            }
        }
        return null;
    }

    private static String str(MediaMetadata md, String key) {        CharSequence cs = md.getText(key);
        return cs == null ? "" : cs.toString().trim();
    }

    private synchronized void refresh() {
        MediaController current = controller;
        if (current == null) {
            snapPlaying = false;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long posMs = 0L;
        PlaybackState st = current.getPlaybackState();
        if (st != null) {
            posMs = st.getPosition();
            if (st.getState() == PlaybackState.STATE_PLAYING) {
                long drift = now - st.getLastPositionUpdateTime();
                float speed = st.getPlaybackSpeed();
                // Некоторые плееры отдают STATE_PLAYING с speed=0. Для них
                // считаем обычное воспроизведение 1x, а не замираем навсегда.
                if (!(speed > 0f)) {
                    speed = 1f;
                }
                if (drift > 0) {
                    posMs += (long) (drift * speed);
                }
            }
        }

        // Плеер на старте трека может отдать -1: панель текста в этом случае
        // не знает, где рисоваться, и не показывается до первой строки.
        if (posMs < 0) {
            posMs = 0;
        }

        // Пока плеер не догнал seek, показываем позицию, куда перемотали.
        long sp = seekPos;
        if (sp >= 0) {
            if (now < seekUntil) {
                posMs = sp;
                forcePush = true;
            } else {
                seekPos = -1;
            }
        }

        // Позиция для интерфейса обновляется каждый тик, чтобы UI рисовал
        // плавный прогресс, а не прыжок раз в секунду.
        snapPosMs = posMs;
        snapWallMs = now;
        boolean curPlaying = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        snapPlaying = curPlaying;
        float curSpeed = 0f;
        if (curPlaying && st != null) {
            curSpeed = st.getPlaybackSpeed();
            if (!(curSpeed > 0f)) {
                curSpeed = 1f;
            }
        }

        // Скачок позиции при неизменном треке: кнопка «предыдущий» начинает
        // песню заново, а также внешняя перемотка. Считаем ожидаемую позицию
        // с реальной скоростью плеера и не подменяем ею настоящую позицию.
        if (lastPushState == PlaybackState.STATE_PLAYING
                && curPlaying && lastPushWallMs > 0 && lastPushSpeed > 0f) {
            long elapsed = now - lastPushWallMs;
            long expected = lastPushPos + (long) (elapsed * lastPushSpeed);
            boolean sameTrack = true;
            try {
                MediaMetadata curMd = current.getMetadata();
                String curTitle = curMd == null
                        ? title : str(curMd, MediaMetadata.METADATA_KEY_TITLE);
                String curArtist = curMd == null
                        ? artist : str(curMd, MediaMetadata.METADATA_KEY_ARTIST);
                if (curArtist.isEmpty() && curMd != null) {
                    curArtist = str(curMd, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                }
                sameTrack = curTitle != null && curTitle.equals(title)
                        && curArtist.equals(artist);
            } catch (Throwable ignored) {
            }
            if (Math.abs(curSpeed - lastPushSpeed) > 0.01f) {
                // Смена скорости — не перемотка. Просто перезапускаем baseline
                // и заставляем proxy публиковать новую скорость.
                lastPushPos = posMs;
                lastPushWallMs = now;
                lastPushState = PlaybackState.STATE_PLAYING;
                lastPushSpeed = curSpeed;
                forcePush = true;
            } else if (sameTrack && lastPushPos >= 0
                    && Math.abs(posMs - expected) > 3000) {
                // Текст уже загружен: не рвём его сетью. Меняем только
                // невидимый маркер новой песни, чтобы ColorOS перечитал
                // строки с новой позиции (prev/seek), и фиксируем baseline.
                jumpGen++;
                lastMetaSig = "";
                lastIndex = Integer.MIN_VALUE;
                forcePush = true;
                lastPushPos = posMs;
                lastPushWallMs = now;
                lastPushState = PlaybackState.STATE_PLAYING;
                lastPushSpeed = curSpeed;
                Log.i(TAG, "position jump, republish pos=" + posMs);
            }
        } else if (lastPushState == PlaybackState.STATE_PAUSED
                && !curPlaying && lastPushPos >= 0
                && Math.abs(posMs - lastPushPos) > 500) {
            // Перемотка/рестарт штатными кнопками плеера, пока он на паузе:
            // состояние proxy тоже нужно сдвинуть, иначе ползунок и текст
            // остаются на старой позиции.
            jumpGen++;
            lastMetaSig = "";
            lastIndex = Integer.MIN_VALUE;
            forcePush = true;
            lastPushPos = posMs;
            lastPushWallMs = now;
            lastPushSpeed = 0f;
            Log.i(TAG, "paused position jump, republish pos=" + posMs);
        }

        String line = null;
        List<Lrc.Line> cur = lines;
        int idx = Lrc.indexAt(cur, posMs);
        if (cur != null && idx >= 0 && idx < cur.size()) {
            line = cur.get(idx).text;
        }

        if (idx != lastIndex || !posted) {
            lastIndex = idx;
            postNotification(line);
        }
        if (proxyEnabled() && controller != null) {
            publishProxy(line, posMs);
        }
    }

    private boolean proxyEnabled() {
        // По умолчанию включено: без прокси-сессии ColorOS не видит наш текст.
        return getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("proxy", true);
    }

    /** Создаёт медиасессию-двойник и пробрасывает управление реальному плееру. */

    
    // ---- управление из интерфейса приложения ----

    public static boolean isPlaying() {
        MediaListener l = instance;
        if (l == null || l.controller == null) {
            return false;
        }
        try {
            android.media.session.PlaybackState ps = l.controller.getPlaybackState();
            return ps != null && ps.getState() == android.media.session.PlaybackState.STATE_PLAYING;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Строки в том же виде, в каком они уходят на экран блокировки. */
    public static List<Lrc.Line> displayLines() {
        MediaListener l = instance;
        return l == null ? null : l.lines;
    }

    public static void togglePlay() {
        MediaListener l = instance;
        if (l == null || l.controller == null) {
            return;
        }
        try {
            android.media.session.MediaController.TransportControls tc =
                    l.controller.getTransportControls();
            if (isPlaying()) {
                tc.pause();
            } else {
                tc.play();
            }
        } catch (Throwable ignored) {
        }
    }

    public static void nextTrack() {
        MediaListener l = instance;
        if (l != null && l.controller != null) {
            try {
                l.controller.getTransportControls().skipToNext();
            } catch (Throwable ignored) {
            }
        }
    }

    public static void prevTrack() {
        MediaListener l = instance;
        if (l != null && l.controller != null) {
            try {
                l.controller.getTransportControls().skipToPrevious();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Открывает приложение плеера, который играет сейчас. */
    public static boolean openPlayer(android.content.Context c) {
        try {
            String pkg = snapPackage;
            if (pkg == null || pkg.isEmpty()) {
                return false;
            }
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) {
                return false;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void ensureProxy() {
        if (proxy == null) {
            proxy = new MediaSession(this, "LyricBridgeProxy");
            // Активность сессии задаём до активации: после setActive система её меняет.
            proxy.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            // Свой media-button receiver нужен, чтобы аппаратные кнопки,
            // попавшие в proxy-сессию, пересылались реальному плееру, а не
            // терялись.
            proxy.setMediaButtonReceiver(PendingIntent.getBroadcast(this, 0,
                    new Intent(this, ProxyButtonReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            proxy.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                fwd(0);
            }

            @Override
            public void onPause() {
                fwd(1);
            }

            @Override
            public void onSkipToNext() {
                fwd(2);
            }

            @Override
            public void onSkipToPrevious() {
                fwd(3);
            }

            @Override
            public void onSeekTo(long pos) {
                if (controller != null) {
                    controller.getTransportControls().seekTo(pos);
                }
                // Заставляем сразу переопубликовать позицию, иначе ползунок
                // откатывается на старое место.
                forcePush = true;
                // Держим новую позицию 2 с: следующий тик иначе перечитает
                // ещё старое состояние Tidal и откатит текст назад.
                seekPos = pos;
                long now = SystemClock.elapsedRealtime();
                seekUntil = now + 2000;
                // И немедленно ставим новую позицию в свою сессию: иначе текст
                // остаётся на старой строке, пока Tidal не обновит состояние.
                try {
                    if (proxy != null) {
                        PlaybackState actual = controller == null ? null : controller.getPlaybackState();
                        int st = actual != null ? actual.getState()
                                : (lastPushState >= 0 ? lastPushState : PlaybackState.STATE_PLAYING);
                        st = st == PlaybackState.STATE_PLAYING
                                ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
                        float sp = 0f;
                        if (st == PlaybackState.STATE_PLAYING) {
                            sp = actual == null ? 1f : actual.getPlaybackSpeed();
                            if (!(sp > 0f)) {
                                sp = 1f;
                            }
                        }
                        proxy.setPlaybackState(new PlaybackState.Builder()
                                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                                        | PlaybackState.ACTION_PLAY_PAUSE
                                        | PlaybackState.ACTION_SKIP_TO_NEXT
                                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                                        | PlaybackState.ACTION_SEEK_TO)
                                .setState(st, pos, sp)
                                .build());
                        lastPushPos = pos;
                        lastPushWallMs = now;
                        lastPushState = st;
                        lastPushSpeed = sp;
                    }
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void onStop() {
                fwd(1);
            }
            });
        }
        if (!proxyActive) {
            proxy.setActive(true);
            proxyActive = true;
        }
    }

    /** Убирает нашу сессию из списка, если реального плеера больше нет. */
    private void deactivateProxy() {
        if (proxy != null) {
            try {
                proxy.setPlaybackState(new PlaybackState.Builder()
                        .setState(PlaybackState.STATE_STOPPED, 0L, 0f).build());
                proxy.setMetadata(new MediaMetadata.Builder().build());
                proxy.setActive(false);
            } catch (Throwable ignored) {
            }
        }
        proxyActive = false;
        proxyPublished = false;
    }

    private void fwd(int what) {
        if (controller == null) {
            return;
        }
        MediaController.TransportControls tc = controller.getTransportControls();
        if (what == 0) {
            tc.play();
        } else if (what == 1) {
            tc.pause();
        } else if (what == 2) {
            tc.skipToNext();
        } else {
            tc.skipToPrevious();
        }
    }

    /**
     * Публикует текст так же, как это делает QQ Music: текущая строка идёт в TITLE,
     * полный LRC - в ucar.media.metadata.LYRICS_WHOLE. Именно эти поля читает
     * оболочка ColorOS для экрана блокировки и AOD.
     */
    private void publishProxy(String line, long posMs) {
        // Снимок для интерфейса: UI читает его в любой момент.
        snapArtist = artist;
        snapTitle = title;
        snapDurSec = durMs > 0 ? durMs / 1000L : 0L;
        snapPosMs = posMs;
        snapArt = artBitmap;

        String raw = lrcRaw;
        boolean hasLyrics = raw != null && !raw.trim().isEmpty();
        if (!hasLyrics) {
            if (!title.isEmpty()) {
                // Даже без загруженного текста отдаём строку с названием:
                // публикация «текста нет» гасит панель на локскрине.
                raw = "[00:00.00]" + title;
                hasLyrics = true;
            } else {
                raw = "";
            }
        }
        // После перезапуска трека метаданные переопубликуются с невидимым
        // маркером (см. dispTitle) - SystemUI видит "новую песню" и заново
        // инициализирует слой текста.
        ensureProxy();
        String head = line != null && !line.isEmpty() ? line : title;
        int curIdx = Lrc.indexAt(lines, posMs);

        String sig = trackKey + "\u0000" + (hasLyrics ? head : "-") + "\u0000"
                + lrcRaw + "\u0000" + lyricsRev + "\u0000" + artUri + "\u0000"
                + artLoadedFor + "\u0000" + (artBitmap != null) + "\u0000" + artSeq
                + "\u0000" + durMs + "\u0000" + jumpGen + "\u0000" + curIdx;

        // Обложку пробуем загрузить независимо от того, изменилась ли
        // сигнатура: URI может прийти отдельным сообщением, а неудачная
        // загрузка должна уметь повториться.
        if (!artUri.isEmpty() && artBitmap == null && !artUri.equals(artLoadedFor)
                && !artUri.equals(artLoadingFor)
                && SystemClock.elapsedRealtime() >= artFailUntil) {
            loadArt(artUri);
        }

        if (!sig.equals(lastMetaSig)) {
            lastMetaSig = sig;

            // Маркер только в TITLE: SystemUI сравнивает отображаемое название
            // и перезагружает текст как для новой песни. songName в lyricInfo
            // оставляем чистым, иначе парсер не находит строки.
            // Длина маркера циклически меняется 1..8. Старый Math.min(…, 8)
            // после восьмого перезапуска переставал менять заголовок.
            String dispTitle = title + zwsp((jumpGen % 8) + 1);
            MediaMetadata.Builder mb = new MediaMetadata.Builder();
            mb.putText(MediaMetadata.METADATA_KEY_TITLE, dispTitle);
            mb.putText(MediaMetadata.METADATA_KEY_ARTIST, artist);
            mb.putText(MediaMetadata.METADATA_KEY_ALBUM, title);
            mb.putText("ucar.media.metadata.UCAR_TITLE", title);
            mb.putText("ucar.media.metadata.UCAR_ARTIST", artist);
            mb.putString(MediaMetadata.METADATA_KEY_MEDIA_ID,
                    Integer.toHexString(trackKey.hashCode() ^ (jumpGen * 7919)));

            // SystemUI (OplusMediaDataManagerExImpl.loadLyricInBg) парсит текст
            // только если songId отличается от предыдущего. При неизменном
            // songId он возвращает данные с пустым списком строк — панель
            // гаснет. Поэтому делаем songId уникальным для каждой публикации.
            publishSeq++;
            int songId = Math.abs((title + artist).hashCode() * 31 + publishSeq);
            // Ветки «текста нет» больше нет: панель на локскрине гасится
            // именно публикацией noLyric=true, поэтому всегда отправляем
            // хотя бы строку с названием.
            mb.putText("ucar.media.metadata.LYRICS_WHOLE", raw);
            mb.putString("lyricInfo", infoJson(title, artist, raw, false, songId));

            android.graphics.Bitmap artBmp = artBitmap;
            if (artBmp != null) {
                mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artBmp);
                mb.putBitmap(MediaMetadata.METADATA_KEY_ART, artBmp);
            }
            if (!artUri.isEmpty()) {
                mb.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, artUri);
            }
            if (durMs > 0) {
                mb.putLong(MediaMetadata.METADATA_KEY_DURATION, durMs);
            }
            MediaMetadata built = mb.build();
            lastProxyMetadata = built;
            proxy.setMetadata(built);
            Log.i(TAG, "PUB pos=" + posMs + " lyrics=" + hasLyrics + " head=" + head);
        }

        PlaybackState st = controller == null ? null : controller.getPlaybackState();
        int state = st != null && st.getState() == PlaybackState.STATE_PLAYING
                ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        float speed = 0f;
        if (state == PlaybackState.STATE_PLAYING && st != null) {
            speed = st.getPlaybackSpeed();
            if (!(speed > 0f)) {
                speed = 1f;
            }
        }

        if (state != lastPushState || forcePush || Math.abs(speed - lastPushSpeed) > 0.001f) {
            lastPushState = state;
            lastPushPos = posMs;
            lastPushWallMs = SystemClock.elapsedRealtime();
            lastPushSpeed = speed;
            forcePush = false;
            proxy.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                    .setState(state, posMs, speed)
                    .build());
        }
        proxyPublished = true;

        if (state == PlaybackState.STATE_PLAYING) {
            startSilentAudio();
        } else {
            stopSilentAudio();
        }
    }

    /** Невидимые маркеры: заставляют SystemUI увидеть "новую песню". */
    private static String zwsp(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append('\u200B');
        }
        return b.toString();
    }

    /** JSON для ключа lyricInfo — ровно та схема, что читает SystemUI. */
    private static String infoJson(String song, String artist, String lyric,
                                   boolean noLyric, int songId) {
        return "{\"songName\":\"" + esc(song) + "\","
                + "\"noLyric\":" + noLyric + ","
                + "\"lyricType\":0,"
                + "\"transLyric\":\"\","
                + "\"txtLyric\":\"\","
                + "\"artist\":\"" + esc(artist) + "\","
                + "\"lyric\":\"" + esc(lyric) + "\","
                + "\"id\":0,"
                + "\"songId\":" + songId + "}";
    }

    /** Скачивает обложку по URL и держит её в памяти как Bitmap. */
    private void loadArt(final String url) {
        final String want = url;
        final String wantKey = trackKey;
        final int myGen = artGen;
        artLoadingFor = url; // помечаем, чтобы не запускать параллельные загрузки
        new Thread(new Runnable() {
            @Override
            public void run() {
                android.graphics.Bitmap bm = null;
                try {
                    if (want.startsWith("http://") || want.startsWith("https://")) {
                        java.net.HttpURLConnection c =
                                (java.net.HttpURLConnection) new java.net.URL(want).openConnection();
                        c.setConnectTimeout(8000);
                        c.setReadTimeout(8000);
                        c.setRequestProperty("User-Agent", "LyricBridge/1.0");
                        java.io.InputStream in = c.getInputStream();
                        try {
                            bm = android.graphics.BitmapFactory.decodeStream(in);
                        } finally {
                            in.close();
                        }
                        c.disconnect();
                    } else {
                        // Локальные плееры нередко отдают content:// или file://.
                        try (java.io.InputStream in = getContentResolver()
                                .openInputStream(android.net.Uri.parse(want))) {
                            if (in != null) {
                                bm = android.graphics.BitmapFactory.decodeStream(in);
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "art load failed", t);
                }
                synchronized (MediaListener.this) {
                    if (myGen != artGen || !wantKey.equals(trackKey) || !want.equals(artUri)) {
                        // Пока картинка качалась, трек/URI уже сменился. Старый
                        // ответ нельзя записывать в обложку нового трека.
                        return;
                    }
                    artLoadingFor = "";
                    if (bm != null) {
                        artBitmap = bm;
                        artLoadedFor = want;
                        artSeq++;
                        lastMetaSig = "";
                        Log.i(TAG, "art loaded " + bm.getWidth() + "x" + bm.getHeight());
                    } else {
                        artFailUntil = SystemClock.elapsedRealtime() + 15000L;
                    }
                }
            }
        }, "art-fetch").start();
    }

    /**
     * Тихий аудиопоток + аудиофокус.
     *
     * ColorOS рисует полноэкранный текст только для приложений, которые реально
     * играют звук: одного STATE_PLAYING в сессии ей мало. Транзиентный фокус с
     * MAY_DUCK не останавливает Tidal, а лишь слегка приглушает его.
     */
    private void startSilentAudio() {
        if (silentRunning) {
            return;
        }
        try {
            audioManager = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            android.media.AudioAttributes attrs = new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            android.media.AudioFormat fmt = new android.media.AudioFormat.Builder()
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(8000)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            int min = android.media.AudioTrack.getMinBufferSize(8000,
                    android.media.AudioFormat.CHANNEL_OUT_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT);
            final android.media.AudioTrack track = new android.media.AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(Math.max(min, 8192))
                    .setTransferMode(android.media.AudioTrack.MODE_STREAM)
                    .build();
            // Фокус НЕ запрашиваем: он приглушал настоящий плеер (duck).
            // Тихий поток нужен только чтобы система видела активное аудио.
            track.play();
            silentTrack = track;
            silentRunning = true;
            final int gen = ++silentGen;
            Log.i(TAG, "silent audio started");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] zeros = new byte[1024];
                    // Локальная ссылка и поколение: старый writer не должен
                    // начать писать в новый AudioTrack после pause/resume.
                    while (silentRunning && gen == silentGen) {
                        try {
                            track.write(zeros, 0, zeros.length);
                        } catch (Throwable t) {
                            break;
                        }
                    }
                }
            }, "silent-audio").start();
        } catch (Throwable t) {
            Log.w(TAG, "silent audio failed", t);
        }
    }

    private void stopSilentAudio() {
        silentRunning = false;
        silentGen++;
        android.media.AudioTrack track = silentTrack;
        silentTrack = null;
        try {
            if (track != null) {
                track.stop();
                track.release();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (audioManager != null) {
                // Ничего не отпускаем: фокус мы не брали.
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Дисковый кэш текстов: один файл на пару исполнитель+название.
     * Длительность намеренно не входит в ключ: один и тот же трек в другом
     * плеере может отличаться на секунду и всё равно должен найтись офлайн.
     */
    private java.io.File cacheFile(String artist, String title) {
        String key = "v6\u0000" + (artist == null ? "" : artist.trim().toLowerCase())
                + "\u0000" + (title == null ? "" : title.trim().toLowerCase());
        String name;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
            }
            name = hex + ".lrc";
        } catch (Throwable t) {
            name = Integer.toHexString(key.hashCode()) + ".lrc";
        }
        java.io.File dir = new java.io.File(getFilesDir(), "lyrics");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new java.io.File(dir, name);
    }

    private String readCache(String artist, String title) {
        try {
            java.io.File f = cacheFile(artist, title);
            if (!f.exists() || f.length() == 0 || f.length() > 2 * 1024 * 1024L) {
                return null;
            }
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int off = 0;
            try {
                while (off < b.length) {
                    int r = in.read(b, off, b.length - off);
                    if (r < 0) {
                        break;
                    }
                    off += r;
                }
            } finally {
                in.close();
            }
            String s = new String(b, "UTF-8");
            if (Lrc.parse(s).isEmpty()) {
                // Повреждённый/недописанный кэш не должен навсегда блокировать
                // повторную загрузку текста.
                f.delete();
                return null;
            }
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    private void writeCache(String artist, String title, String raw) {
        if (Lrc.parse(raw).isEmpty()) {
            return;
        }
        java.io.File tmp = null;
        try {
            java.io.File f = cacheFile(artist, title);
            tmp = new java.io.File(f.getParentFile(),
                    f.getName() + ".tmp." + Thread.currentThread().getId());
            java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
            try {
                out.write(raw.getBytes("UTF-8"));
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(f)) {
                // На некоторых ФС rename поверх существующего файла не удаётся.
                f.delete();
                if (!tmp.renameTo(f)) {
                    tmp.delete();
                }
            }
        } catch (Throwable t) {
            if (tmp != null) {
                tmp.delete();
            }
            Log.w(TAG, "cache write failed", t);
        }
    }

    /** Экранирование строки для вставки в JSON. */
    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Текст песни", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Строка текста текущего трека");
        ch.setShowBadge(false);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }

    private void postNotification(String line) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        String head = line != null && !line.isEmpty() ? line : (status.isEmpty() ? "…" : status);
        String sub = title.isEmpty() ? "Нет активного трека" : (artist.isEmpty() ? title : artist + " — " + title);

        // Тап по карточке и по уведомлению открывает прозрачный переходник,
        // который сразу запускает настоящее приложение плеера.
        Intent open = new Intent(this, OpenPlayerActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this, 78, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT);

        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(head)
                .setContentText(sub)
                .setStyle(new Notification.BigTextStyle().bigText(head).setSummaryText(sub))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(pi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT);

        try {
            Notification n = b.build();
            nm.notify(NOTIF_ID, n);
            // Держим процесс в foreground: иначе ColorOS выгружает приложение,
            // служба отваливается и текст на локскрине пропадает.
            try {
                startForeground(NOTIF_ID, n);
            } catch (Throwable ignored) {
            }
            posted = true;
        } catch (Throwable t) {
            Log.w(TAG, "notify", t);
        }
    }

    @Override
    public void onDestroy() {
        connected = false;
        if (instance == this) {
            instance = null;
        }
        handler.removeCallbacksAndMessages(null);
        clearSessionState();
        if (sessionManager != null) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(this);
            } catch (Throwable ignored) {
            }
        }
        sessionsListenerAdded = false;
        if (controller != null && controllerCallback != null) {
            try {
                controller.unregisterCallback(controllerCallback);
            } catch (Throwable ignored) {
            }
        }
        controller = null;
        controllerCallback = null;
        if (proxy != null) {
            try {
                proxy.release();
            } catch (Throwable ignored) {
            }
            proxy = null;
        }
        stopSilentAudio();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(NOTIF_ID);
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
