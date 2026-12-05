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
import com.xy.promisepromise.service.PomodoroService;
import com.xy.promisepromise.sync.SyncClient;
import com.xy.promisepromise.sync.SyncStore;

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
    /** 主动拉取间隔（§14.8：前台可见时定时增量拉取） */
    private static final long SYNC_PULL_INTERVAL_MS = 8000L;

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

    // ---------------- 同步（SPEC §14.8） ----------------
    private final SyncStore syncStore;
    /** 服务端返回的原始状态（本地缓存与增量合并都基于它） */
    private Map<String, Object> rawState;
    /** 是否处于离线状态 */
    private boolean offline;
    /** 应用是否在前台（决定要不要定时拉取） */
    private boolean foreground;
    /** push 失败后的指数退避（毫秒） */
    private int pushBackoffMs = 1000;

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
        this.syncStore = new SyncStore(this.appContext);
        PomodoroService.bindController(this);
        main.postDelayed(syncTick, SYNC_PULL_INTERVAL_MS);
    }

    /** 应用回到前台：立刻增量拉取一次（§14.16：主动拉取是同步的必要条件） */
    public void resume() {
        foreground = true;
        pullChanges();
    }

    /** 应用退到后台：停止定时拉取（前台服务仍在，计时与响铃不受影响） */
    public void pause() {
        foreground = false;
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
                    offline = false;
                    // 应用被系统杀掉后重启：从服务端恢复计时状态并重新拉起前台服务
                    if (prefs.backgroundRing() && state != null && state.timer.isRunning()) {
                        PomodoroService.start(appContext);
                    }
                    postChanged(null);
                } catch (ApiException e) {
                    offline = (e.status() == 0);
                    loadCachedState();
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
                    offline = false;
                    pushBackoffMs = 1000;
                    afterWrite(method, path);
                    postChanged(warningsOf(res));
                } catch (ApiException e) {
                    if (handleOfflineWrite(method, path, body)) return;
                    postError(e.getMessage());
                }
            }
        });
    }

    /** 写成功后的副作用：计时开始 / 结束要同步前台服务 */
    private void afterWrite(String method, String path) {
        if ("POST".equals(method) && "/api/timer/start".equals(path)) {
            PomodoroService.start(appContext);
        }
        if ("POST".equals(method) && "/api/timer/stop".equals(path)) {
            PomodoroService.stop(appContext);
        }
        if (syncStore.pendingCount() > 0) schedulePush();
    }

    private ApiClient api() {
        return new ApiClient(prefs.server(), prefs.token());
    }

    private void applyState(Map<String, Object> res) {
        Object s = res.get("state");
        if (s instanceof Map) {
            rawState = castMap(s);
            state = AppState.fromJson(rawState);
            syncStore.saveState(com.xy.promisepromise.json.JsonWriter.write(rawState));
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
        notifyRung(at, timer.str("kind", "focus"));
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

    // ---------------- 同步（SPEC §14.8 / §14.16） ----------------

    private final Runnable syncTick = new Runnable() {
        @Override
        public void run() {
            if (foreground) pullChanges();
            main.postDelayed(this, SYNC_PULL_INTERVAL_MS);
        }
    };

    private final Runnable pushRetry = new Runnable() {
        @Override
        public void run() {
            if (syncStore.pendingCount() == 0) return;
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        pushPending();
                        pushBackoffMs = 1000;
                    } catch (ApiException e) {
                        offline = (e.status() == 0);
                        pushBackoffMs = Math.min(pushBackoffMs * 2, 30000);
                        schedulePush();
                    }
                }
            });
        }
    };

    /** 同步状态文案（今日页顶栏） */
    public String syncStatus() {
        StringBuilder sb = new StringBuilder();
        if (offline) sb.append("离线 ｜ ");
        sb.append("已同步 rev=").append(syncStore.lastRev());
        sb.append(" ｜ 待推送 ").append(syncStore.pendingCount()).append(" 条");
        String at = syncStore.lastSyncAt();
        sb.append(" ｜ 上次同步 ").append(at.isEmpty() ? "（尚未同步）" : at);
        return sb.toString();
    }

    public boolean isOffline() {
        return offline;
    }

    /**
     * 主动拉取（§14.16：这是「同步」与「碰巧刷新」的区别）。
     * 先推后拉：先把自己未同步的改动推上去，服务端合并后才拉，
     * 这样本地未同步的改动不会被服务端旧值覆盖。
     */
    public void pullChanges() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (syncStore.pendingCount() > 0) pushPending();
                    SyncClient client = new SyncClient(prefs.server(), prefs.token());
                    SyncClient.PullResult result = client.pull(syncStore.lastRev());
                    if (result.truncated && result.fullState != null) {
                        rawState = result.fullState;
                        state = AppState.fromJson(rawState);
                        saveCache();
                    } else if (!result.changes.isEmpty()) {
                        boolean changed = false;
                        for (Map<String, Object> change : result.changes) {
                            if (applyChange(change)) changed = true;
                        }
                        if (changed) {
                            state = AppState.fromJson(rawState);
                            saveCache();
                        }
                    }
                    syncStore.setLastRev(result.rev);
                    syncStore.setLastSyncAt(nowIso());
                    offline = false;
                    pushBackoffMs = 1000;
                    // 必须在主线程刷新界面（后台线程直接碰 View 会崩）
                    postChanged(null);
                } catch (ApiException e) {
                    offline = (e.status() == 0);
                    loadCachedState();
                    postChanged(null);
                }
            }
        });
    }

    /** 把待推送队列推给服务端；成功后用服务端返回的权威状态覆盖本地 */
    private void pushPending() throws ApiException {
        List<Map<String, Object>> queue = syncStore.pending();
        if (queue.isEmpty()) return;
        SyncClient client = new SyncClient(prefs.server(), prefs.token());
        SyncClient.PushResult result = client.push(syncStore.lastRev(), queue);
        if (result.state != null) {
            rawState = result.state;
            state = AppState.fromJson(rawState);
            saveCache();
        }
        syncStore.setLastRev(result.rev);
        syncStore.savePending(new ArrayList<Map<String, Object>>());
        if (!result.conflicts.isEmpty()) {
            postNotice("部分本地改动被服务端较新版本覆盖：" + join(result.conflicts));
        }
        if (!result.errors.isEmpty()) {
            postNotice("部分本地改动被服务端拒绝：" + join(result.errors));
        }
    }

    /** push 失败后的指数退避重试（1s -> 2s -> 4s -> 8s -> 最长 30s） */
    private void schedulePush() {
        main.postDelayed(pushRetry, pushBackoffMs);
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append("；");
            sb.append(s);
        }
        return sb.toString();
    }

    private void postNotice(final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                notifyNotice(message);
            }
        });
    }

    /**
     * 离线时的写操作：只允许「不含规则判定」的字段级改动入队（§14.8）。
     * 其余写操作离线时直接报错 —— 客户端**不得**在本地重实现 R1~R15（§12.1）。
     */
    private boolean handleOfflineWrite(String method, String path, Object body) {
        if (!(body instanceof Map)) return false;
        Map<String, Object> payload = castMap(body);
        if ("PUT".equals(method) && "/api/settings".equals(path)) {
            String ts = nowIso();
            boolean queued = false;
            for (Map.Entry<String, Object> e : payload.entrySet()) {
                Map<String, Object> value = new LinkedHashMap<String, Object>();
                value.put(e.getKey(), e.getValue());
                Map<String, Object> fieldTs = new LinkedHashMap<String, Object>();
                fieldTs.put(e.getKey(), ts);
                Map<String, Object> change = new LinkedHashMap<String, Object>();
                change.put("path", "settings/" + e.getKey());
                change.put("value", value);
                change.put("updatedAt", ts);
                change.put("fieldUpdatedAt", fieldTs);
                syncStore.enqueue(change);
                queued = true;
            }
            if (!queued) return false;
            offline = true;
            applyLocalSettings(payload);
            postChanged(null);
            postNotice("当前离线：改动已排队，联网后自动同步");
            return true;
        }
        if ("PATCH".equals(method) && path.startsWith("/api/activities/")) {
            String id = path.substring("/api/activities/".length());
            Map<String, Object> current = findActivity(id);
            if (current == null) return false;
            if (!payload.containsKey("title") && !payload.containsKey("estimate")) return false;
            String ts = nowIso();
            Map<String, Object> merged = new LinkedHashMap<String, Object>(current);
            Map<String, Object> fieldTs = new LinkedHashMap<String, Object>();
            String[] keys = {"title", "estimate"};
            for (String k : keys) {
                if (payload.containsKey(k)) {
                    merged.put(k, payload.get(k));
                    fieldTs.put(k, ts);
                }
            }
            Map<String, Object> change = new LinkedHashMap<String, Object>();
            change.put("path", "activityList/" + id);
            change.put("value", merged);
            change.put("updatedAt", ts);
            change.put("fieldUpdatedAt", fieldTs);
            syncStore.enqueue(change);
            offline = true;
            applyLocalActivity(merged);
            postChanged(null);
            postNotice("当前离线：改动已排队，联网后自动同步");
            return true;
        }
        return false;
    }

    private Map<String, Object> findActivity(String id) {
        if (rawState == null) return null;
        List<Object> list = childList(rawState, "activityList");
        if (list == null) return null;
        for (Object o : list) {
            if (o instanceof Map && id.equals(String.valueOf(castMap(o).get("id")))) {
                return castMap(o);
            }
        }
        return null;
    }

    /** 离线时把设置改动回填到本地缓存（只是回显用户输入，不做任何规则判定） */
    private void applyLocalSettings(Map<String, Object> payload) {
        if (rawState == null) return;
        Map<String, Object> settings = childMap(rawState, "settings");
        if (settings == null) return;
        for (Map.Entry<String, Object> e : payload.entrySet()) {
            settings.put(e.getKey(), e.getValue());
        }
        state = AppState.fromJson(rawState);
        saveCache();
    }

    /** 离线时把活动改动回填到本地缓存 */
    private void applyLocalActivity(Map<String, Object> merged) {
        if (rawState == null) return;
        List<Object> list = childList(rawState, "activityList");
        if (list == null) return;
        String id = String.valueOf(merged.get("id"));
        for (int i = 0; i < list.size(); i++) {
            Object o = list.get(i);
            if (o instanceof Map && id.equals(String.valueOf(castMap(o).get("id")))) {
                list.set(i, merged);
                state = AppState.fromJson(rawState);
                saveCache();
                return;
            }
        }
    }

    /**
     * 响铃的统一入口（前台轮询与前台服务共用）：
     * 用 settled.at 去重，保证 ack 只发生一次（§14.12）。
     */
    public void notifyRung(String settledAt, String kind) {
        if (settledAt == null || settledAt.isEmpty() || settledAt.equals(lastRungAt)) return;
        lastRungAt = settledAt;
        onRung(kind);
    }

    /** 固定格式的 UTC 毫秒时间戳（与服务器同一口径，字典序即时间序） */
    private static String nowIso() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date());
    }

    /**
     * 把服务端推来的实体变更合并进本地状态。
     * 服务端是权威侧：直接采用服务端下发的实体值（裁决已在服务端完成）。
     */
    private boolean applyChange(Map<String, Object> change) {
        if (rawState == null) return false;
        String path = String.valueOf(change.get("path"));
        Object value = change.get("value");
        int slash = path.indexOf('/');
        if (slash < 0) return false;
        String head = path.substring(0, slash);
        String key = path.substring(slash + 1);
        if ("settings".equals(head)) {
            Map<String, Object> settings = childMap(rawState, "settings");
            if (settings == null || !(value instanceof Map)) return false;
            Object v = castMap(value).get(key);
            if (v == null) return false;
            settings.put(key, v);
            return true;
        }
        if ("today".equals(head)) {
            Map<String, Object> today = childMap(rawState, "today");
            if (today == null) return false;
            int inner = key.indexOf('/');
            if (inner > 0) {
                String sub = key.substring(0, inner);
                String id = key.substring(inner + 1);
                List<Object> list = childList(today, sub);
                if (list == null) return false;
                String idField = "committed".equals(sub) ? "activityId" : "id";
                return upsert(list, idField, id, value);
            }
            if (!(value instanceof Map)) return false;
            Object v = castMap(value).get(key);
            if (v == null) return false;
            today.put(key, v);
            return true;
        }
        if ("activityList".equals(head)) {
            List<Object> list = childList(rawState, "activityList");
            if (list == null) return false;
            return upsert(list, "id", key, value);
        }
        if ("records".equals(head)) {
            List<Object> list = childList(rawState, "records");
            if (list == null) return false;
            return upsert(list, "date", key, value);
        }
        return false;
    }

    private boolean upsert(List<Object> list, String idField, String id, Object value) {
        int index = -1;
        for (int i = 0; i < list.size(); i++) {
            Object o = list.get(i);
            if (o instanceof Map && id.equals(String.valueOf(castMap(o).get(idField)))) {
                index = i;
                break;
            }
        }
        if (value == null) {
            if (index >= 0) {
                list.remove(index);
                return true;
            }
            return false;
        }
        if (index >= 0) list.set(index, value);
        else list.add(value);
        return true;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> childMap(Map<String, Object> parent, String key) {
        Object v = parent.get(key);
        return (v instanceof Map) ? (Map<String, Object>) v : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> childList(Map<String, Object> parent, String key) {
        Object v = parent.get(key);
        return (v instanceof List) ? (List<Object>) v : null;
    }

    private void saveCache() {
        if (rawState == null) return;
        syncStore.saveState(com.xy.promisepromise.json.JsonWriter.write(rawState));
    }

    /** 离线时用本地缓存渲染界面 */
    private void loadCachedState() {
        if (state != null) return;
        String cached = syncStore.cachedState();
        if (cached.isEmpty()) return;
        try {
            Map<String, Object> map = com.xy.promisepromise.json.Json.parseObject(cached);
            rawState = map;
            state = AppState.fromJson(map);
        } catch (Exception e) {
            Log.w(TAG, "读取本地缓存失败", e);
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
