package com.xy.promisepromise.ui;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.J;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;
import com.xy.promisepromise.model.TimerState;
import com.xy.promisepromise.net.ApiClient;
import com.xy.promisepromise.net.ApiException;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用级控制器：持有最后一次完整状态、执行后台请求、驱动计时轮询。
 *
 * - 网络一律在子线程（ExecutorService）执行，结果回主线程
 * - 写操作成功后用服务端返回的完整状态整体刷新（不做增量 diff）
 * - 只有计时器 running 时才每秒轮询 /api/timer/state
 * - 显示用剩余秒数由 endsAt 与本机时间插值得到（客户端不自己计时）
 */
public class AppController {

    public interface Listener {
        /** 状态已更新，视图应整体刷新 */
        void onChanged();

        /** 请求失败 */
        void onError(String message);

        /** 软提示（例如服务端返回的 warnings） */
        void onNotice(String message);
    }

    private static final String TAG = "PP";
    private static final long POLL_INTERVAL_MS = 1000L;

    private final Context appContext;
    private final Prefs prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<Listener>();

    private AppState state;
    private List<RecordRow> records = new ArrayList<RecordRow>();
    private RecordRow todayRecord;
    private Stats stats;
    private boolean polling;
    private String lastRungAt = "";

    private final Runnable pollTick = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            pollOnce();
            main.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    public AppController(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = new Prefs(this.appContext);
    }

    // ---------------- 订阅 ----------------

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    // ---------------- 读取当前数据 ----------------

    public AppState state() {
        return state;
    }

    public List<RecordRow> records() {
        return records;
    }

    public Stats stats() {
        return stats;
    }

    /** 今日实时记录行（GET /api/records 的 today 字段） */
    public RecordRow todayRecord() {
        return todayRecord;
    }

    public Prefs prefs() {
        return prefs;
    }

    /**
     * 显示用剩余秒数：running 时用 endsAt 与本机时间插值（客户端不自己计时），
     * paused 时用服务端给的 remainingSeconds。
     */
    public int displayRemainingSeconds() {
        if (state == null) return 0;
        TimerState t = state.timer;
        if (t.isPaused()) return t.remainingSeconds;
        if (t.isRunning() && t.endsAt != null) {
            long end = parseIso(t.endsAt);
            if (end > 0L) {
                double diff = (end - System.currentTimeMillis()) / 1000.0;
                return (int) Math.max(0, Math.ceil(diff));
            }
        }
        return t.remainingSeconds;
    }

    // ---------------- 请求 ----------------

    /** 拉取完整状态 */
    public void refresh() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = api().get("/api/state");
                    applyState(res);
                    postChanged(null);
                } catch (ApiException e) {
                    postError(e.getMessage());
                }
            }
        });
    }

    /** 拉取记录表与统计（回顾视图） */
    public void refreshReview() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> rec = api().get("/api/records");
                    List<RecordRow> rows = new ArrayList<RecordRow>();
                    Object raw = rec.get("records");
                    if (raw instanceof List) {
                        for (Object o : (List<?>) raw) {
                            if (o instanceof Map) {
                                rows.add(RecordRow.fromJson(J.of(castMap(o))));
                            }
                        }
                    }
                    Object rawToday = rec.get("today");
                    final RecordRow todayRow = (rawToday instanceof Map)
                            ? RecordRow.fromJson(J.of(castMap(rawToday))) : null;
                    Map<String, Object> st = api().get("/api/stats");
                    Object rawStats = st.get("stats");
                    final List<RecordRow> finalRows = rows;
                    final Stats finalStats = (rawStats instanceof Map)
                            ? Stats.fromJson(J.of(castMap(rawStats))) : null;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            records = finalRows;
                            todayRecord = todayRow;
                            stats = finalStats;
                            notifyChanged();
                        }
                    });
                } catch (ApiException e) {
                    postError(e.getMessage());
                }
            }
        });
    }

    /** 写操作：成功后整体刷新服务端返回的完整状态 */
    public void write(final String method, final String path, final Object body) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = api().request(method, path, body);
                    applyState(res);
                    applyReview(res);
                    postChanged(warningsOf(res));
                } catch (ApiException e) {
                    postError(e.getMessage());
                }
            }
        });
    }

    private ApiClient api() {
        return new ApiClient(prefs.server(), prefs.token());
    }

    private void applyState(Map<String, Object> res) {
        Object s = res.get("state");
        if (s instanceof Map) {
            state = AppState.fromJson(castMap(s));
        }
    }

    /** /api/review 额外返回 review 对象（含 stages），据此更新今日回顾行 */
    private void applyReview(Map<String, Object> res) {
        Object raw = res.get("review");
        if (raw instanceof Map) {
            todayRecord = RecordRow.fromJson(J.of(castMap(raw)));
        }
    }

    private static List<String> warningsOf(Map<String, Object> res) {
        List<String> out = new ArrayList<String>();
        Object raw = res.get("warnings");
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                if (o instanceof String) out.add((String) o);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    // ---------------- 轮询 ----------------

    private void pollOnce() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = api().get("/api/timer/state");
                    applyState(res);
                    handleRinging(res);
                    postChanged(null);
                } catch (ApiException e) {
                    // 轮询失败静默重试
                }
            }
        });
    }

    /** 响铃：本地提示音 + 回执 ack + 专注钟结束后自动进入休息（与 Web 版一致） */
    private void handleRinging(Map<String, Object> res) {
        Object raw = res.get("timer");
        if (!(raw instanceof Map)) return;
        J timer = J.of(castMap(raw));
        if (!timer.b("ringing", false)) return;
        J settled = timer.obj("settled");
        String at = settled.str("at", "");
        if (at.isEmpty() || at.equals(lastRungAt)) return;
        lastRungAt = at;
        onRung(timer.str("kind", "focus"));
    }

    private void onRung(String kind) {
        main.post(new Runnable() {
            @Override
            public void run() {
                playBell();
            }
        });
        write("POST", "/api/timer/ack", null);
        if (!"focus".equals(kind)) return;
        final int done = (state == null) ? 0 : state.today.pomodorosCompleted;
        final int every = (state == null || state.settings.longBreakEvery <= 0) ? 4 : state.settings.longBreakEvery;
        final boolean longBreak = done > 0 && done % every == 0;
        final int minutes = (state == null) ? 5
                : (longBreak ? state.settings.longBreakMinutes : state.settings.shortBreakMinutes);
        final String nextKind = longBreak ? "longBreak" : "shortBreak";
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("kind", nextKind);
                body.put("minutes", minutes);
                write("POST", "/api/timer/start", body);
                notifyNotice(longBreak ? "长休息开始（" + minutes + " 分钟）" : "短休息开始（" + minutes + " 分钟）");
            }
        }, 1200L);
    }

    private void playBell() {
        if (state == null || state.settings == null || !state.settings.soundEnabled) return;
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) return;
            final MediaPlayer mp = MediaPlayer.create(appContext, uri);
            if (mp == null) return;
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer player) {
                    try {
                        player.release();
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
            });
            mp.start();
        } catch (Exception e) {
            Log.w(TAG, "播放提示音失败", e);
        }
    }

    // ---------------- 通知 ----------------

    private void postChanged(final List<String> warnings) {
        main.post(new Runnable() {
            @Override
            public void run() {
                updatePolling();
                notifyChanged();
                if (warnings != null && !warnings.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (String w : warnings) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(w);
                    }
                    notifyNotice(sb.toString());
                }
            }
        });
    }

    private void postError(final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : new ArrayList<Listener>(listeners)) {
                    l.onError(message);
                }
            }
        });
    }

    private void notifyChanged() {
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.onChanged();
        }
    }

    private void notifyNotice(String message) {
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.onNotice(message);
        }
    }

    /** 只有 running 时才每秒轮询 */
    private void updatePolling() {
        boolean running = (state != null) && state.timer.isRunning();
        if (running && !polling) {
            polling = true;
            main.post(pollTick);
        } else if (!running && polling) {
            polling = false;
            main.removeCallbacks(pollTick);
        }
    }

    private static long parseIso(String iso) {
        if (iso == null || iso.isEmpty()) return 0L;
        String[] patterns = { "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'" };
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
}
