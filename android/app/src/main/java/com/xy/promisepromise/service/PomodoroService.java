package com.xy.promisepromise.service;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.xy.promisepromise.model.J;
import com.xy.promisepromise.net.ApiClient;
import com.xy.promisepromise.net.ApiException;
import com.xy.promisepromise.ui.AppController;
import com.xy.promisepromise.ui.Prefs;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 前台服务：番茄钟计时提醒（SPEC §14.12）。
 *
 * 要点：
 *   - 常驻通知显示**剩余时间**，按秒更新；点通知回到应用。
 *   - 时间基准是**服务端返回的 endsAt**，本服务**不自己另起一套计时**（避免时钟漂移）。
 *   - 到点发通知 + 播系统默认提示音；ack 与休息衔接统一交给 AppController 的去重闸门，
 *     保证 **ack 只发生一次**。
 *   - 前台服务类型 = specialUse（本服务不做数据同步 / 媒体播放 / 定位，
 *     不属于任何法定类型），子类型在 AndroidManifest 里声明。
 */
public class PomodoroService extends Service {

    private static final String TAG = "PP";
    private static final long POLL_MS = 1000L;

    private static AppController controllerRef;
    private static volatile boolean active;

    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService executor;
    private volatile boolean running;
    private volatile String lastRungAt = "";
    private volatile long endsAtMs = 0L;
    private volatile String timerKind = "focus";

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            pollOnce();
            main.postDelayed(this, POLL_MS);
        }
    };

    /** 让服务能把响铃交给 AppController（统一 ack 与休息衔接） */
    public static void bindController(AppController controller) {
        controllerRef = controller;
    }

    /** 服务是否正在运行（设置页 / 今日页据此显示开关状态） */
    public static boolean isActive() {
        return active;
    }

    public static void start(Context context) {
        Intent intent = new Intent(context, PomodoroService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, "启动前台服务失败", e);
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, PomodoroService.class));
        } catch (Exception ignored) {
            // ignore
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        active = true;
        executor = Executors.newSingleThreadExecutor();
        Notifications.ensureChannels(this);
        running = true;
        main.post(tick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startInForeground("番茄钟计时", "正在准备…");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacks(tick);
        if (executor != null) executor.shutdownNow();
        active = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startInForeground(String title, String text) {
        try {
            android.app.Notification notification = Notifications.buildForeground(this, title, text);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(Notifications.ID_FOREGROUND, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(Notifications.ID_FOREGROUND, notification);
            }
        } catch (Exception e) {
            Log.w(TAG, "前台通知启动失败", e);
        }
    }

    private void updateNotification(String title, String text) {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(Notifications.ID_FOREGROUND, Notifications.buildForeground(this, title, text));
        } catch (Exception ignored) {
            // ignore
        }
    }

    /** 轮询服务端计时状态（服务端是唯一时间基准） */
    private void pollOnce() {
        if (executor == null || executor.isShutdown()) return;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Prefs prefs = new Prefs(getApplicationContext());
                    ApiClient api = new ApiClient(prefs.server(), prefs.token());
                    Map<String, Object> res = api.get("/api/timer/state");
                    Object rawTimer = res.get("timer");
                    if (!(rawTimer instanceof Map)) return;
                    J timer = J.of(castMap(rawTimer));
                    String status = timer.str("status", "idle");
                    String kind = timer.str("kind", "focus");
                    String endsAt = timer.strOrNull("endsAt");
                    boolean ringing = timer.b("ringing", false);
                    J settled = timer.obj("settled");

                    long end = parseIso(endsAt);
                    endsAtMs = end;
                    timerKind = kind;

                    if ("running".equals(status) && end > 0L) {
                        long remain = Math.max(0L, end - System.currentTimeMillis());
                        updateNotification("番茄钟进行中", formatRemain(remain) + "　" + kindLabel(kind));
                    } else if ("paused".equals(status)) {
                        updateNotification("番茄钟已暂停", "剩余 " + formatRemain(timer.i("remainingSeconds", 0) * 1000L));
                    } else {
                        updateNotification("番茄钟计时", "当前没有进行中的番茄钟");
                    }

                    if (ringing) {
                        handleRing(settled.str("at", ""), kind);
                    }
                } catch (ApiException e) {
                    // 网络不通：保持通知，等待下次轮询（不自行计时）
                } catch (Exception e) {
                    Log.w(TAG, "轮询计时状态失败", e);
                }
            }
        });
    }

    /** 到点：发通知 + 交给 AppController 统一 ack（去重，保证只 ack 一次） */
    private void handleRing(final String settledAt, final String kind) {
        if (settledAt.isEmpty() || settledAt.equals(lastRungAt)) return;
        lastRungAt = settledAt;
        Notifications.notifyRing(this, "番茄钟结束", kindLabel(kind) + "完成了");
        AppController controller = controllerRef;
        if (controller != null) {
            controller.notifyRung(settledAt, kind);
        } else {
            // 没有控制器（例如应用被系统杀掉）：自己 ack + 播提示音
            ackOnServer();
            Notifications.playBell(this, true);
        }
    }

    private void ackOnServer() {
        if (executor == null || executor.isShutdown()) return;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Prefs prefs = new Prefs(getApplicationContext());
                    ApiClient api = new ApiClient(prefs.server(), prefs.token());
                    api.post("/api/timer/ack", null);
                } catch (Exception e) {
                    Log.w(TAG, "ack 失败", e);
                }
            }
        });
    }

    static String kindLabel(String kind) {
        if ("shortBreak".equals(kind)) return "短休息";
        if ("longBreak".equals(kind)) return "长休息";
        if ("transaction".equals(kind)) return "事务钟";
        return "番茄钟";
    }

    static String formatRemain(long ms) {
        long total = ms / 1000L;
        long m = total / 60L;
        long s = total % 60L;
        return (m < 10 ? "0" : "") + m + ":" + (s < 10 ? "0" : "") + s;
    }

    static long parseIso(String iso) {
        if (iso == null || iso.isEmpty()) return 0L;
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"};
        for (String p : patterns) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(p, Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = f.parse(iso);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {
                // 试下一个格式
            }
        }
        return 0L;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }
}
