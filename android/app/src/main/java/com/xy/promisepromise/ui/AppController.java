package com.xy.promisepromise.ui;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.account.ProfileStore;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.SystemClock;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.local.LocalEngine;
import com.xy.promisepromise.local.LocalStore;
import com.xy.promisepromise.local.RingtoneStore;
import com.xy.promisepromise.local.ProfileMigration;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.J;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;
import com.xy.promisepromise.model.TimerState;
import com.xy.promisepromise.net.ApiException;
import com.xy.promisepromise.service.PomodoroService;
import com.xy.promisepromise.sync.PeerSyncClient;
import com.xy.promisepromise.util.BackupFiles;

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
import java.util.concurrent.atomic.AtomicReference;

/**
 * 应用级控制器：持有本机完整状态与本地账号，通过本地规则引擎执行所有读写（不依赖任何服务器）。
 *
 * - 所有本地读写仍在子线程（ExecutorService）执行，结果回主线程
 * - 写操作成功后用引擎返回的完整状态整体刷新（不做增量 diff）
 * - 只有计时器 running 时才每秒查询本地计时状态（本地惰性结算）
 * - 显示用剩余秒数由 endsAt 与本机时间插值得到
 */
public class AppController {

    public interface Listener {
        /** 状态已更新，视图应整体刷新 */
        void onChanged();

        /** 请求失败 */
        void onError(String message);

        /** 软提示（例如 warnings） */
        void onNotice(String message);
    }

    /** 导出结果回调（主线程） */
    public interface StateCallback {
        void onReady(String json);

        void onError(String message);
    }

    /** 导入 / 重置结果回调（主线程） */
    public interface DoneCallback {
        void onDone(boolean ok, String message);
    }

    /** 写操作成功回调（主线程；状态已应用并通知监听者之后调用），用于链式写操作 */
    public interface WriteCallback {
        void onSuccess(AppState state);
    }

    private static final String TAG = "PP";
    private static final long POLL_INTERVAL_MS = 1000L;
    /**
     * 应用内共享实例：进程内唯一（MainActivity / TaskDetailActivity 复用同一状态仓库，
     * 不再各自新建控制器，也就不会各自泄漏一条后台线程与一套 1 Hz 轮询）。
     */
    private static AppController sharedInstance;

    private final Context appContext;
    private final Prefs prefs;
    private final ProfileStore profileStore;
    private final LocalEngine engine;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<Listener>();

    private AppState state;
    private List<RecordRow> records = new ArrayList<RecordRow>();
    private RecordRow todayRecord;
    private Stats stats;
    private boolean polling;
    private boolean syncing;
    /**
     * 应用是否在前台。主线程与生命周期回调都会写，轮询线程会读，用 volatile 保证可见性。
     * 应用退到后台后停止 UI 侧的 1 Hz 状态轮询（前台服务 PomodoroService 独立轮询计时与响铃，
     * 后台响铃链路不受影响），回到前台再恢复。
     */
    private volatile boolean foreground;
    /**
     * 响铃去重闸门：同一个 settled.at 只允许放行一次。
     * 判定线程有两个（AppController 自己的 executor 与 PomodoroService 的服务线程），
     * 所以用 AtomicReference + compareAndSet 做原子的「读-改-写」，避免两个线程同时通过
     * check-then-act 造成重复 ack / 重复播铃 / 重复排休息。
     */
    private final AtomicReference<String> lastRungAt = new AtomicReference<String>("");

    private final Runnable pollTick = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            // 应用在后台时跳过状态轮询：前台服务 PomodoroService 仍在独立轮询计时与响铃
            if (!foreground) return;
            pollOnce();
            main.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    /**
     * 只能经 {@link #get(Context)} 创建：保证进程内只有一个控制器。
     * 档案迁移 / 存储分区绑定 / 前台服务绑定都在这里做一次。
     */
    private AppController(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = new Prefs(this.appContext);
        this.profileStore = new ProfileStore(this.appContext);
        LocalStore localStore = new LocalStore(this.appContext);
        // 档案分区：升级后首次运行把旧版键空间（state_json 与全部既有 meta 键）归入默认档案，
        // 此后业务状态、清单、记录与对等同步账本都按档案分区读写，档案之间互不可见。
        String scopeId = ProfileMigration.migrate(this.profileStore, localStore,
                Rules.isoFromMs(System.currentTimeMillis()));
        localStore.setScope(scopeId);
        this.engine = new LocalEngine(new SystemClock(), localStore);
        PomodoroService.bindController(this);
    }

    /**
     * 进程内唯一的控制器：没有就创建一个并缓存起来。
     * 旋转 / 分屏 / 再次进入页面都复用同一实例：构造里的档案迁移、分区绑定、
     * 前台服务绑定与 1 Hz 轮询只跑一次，不再每次进入页面泄漏一条线程与一套轮询器。
     */
    public static synchronized AppController get(Context context) {
        if (sharedInstance == null) {
            sharedInstance = new AppController(context.getApplicationContext());
        }
        return sharedInstance;
    }

    /** 当前进程内共享的控制器（MainActivity 启动后可用）；未创建时返回 null。 */
    public static AppController shared() {
        return sharedInstance;
    }

    /** 应用回到前台：恢复 1 Hz 状态轮询（后台期间跳过的状态在这里补回来） */
    public void resume() {
        foreground = true;
        updatePolling();
    }

    /** 应用退到后台（前台服务仍在，计时与响铃不受影响）：停止 UI 侧轮询以省电 */
    public void pause() {
        foreground = false;
        updatePolling();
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

    /** 今日实时记录行（records 接口的 today 字段） */
    public RecordRow todayRecord() {
        return todayRecord;
    }

    public Prefs prefs() {
        return prefs;
    }

    public ProfileStore profileStore() {
        return profileStore;
    }

    /**
     * 本机状态仓库（按档案分区）。
     * 扩展元数据（对等账本、AI 复盘结果等）都从这里读写，
     * 因此天然跟随当前档案分区：切换档案后读到的是本档案自己的数据。
     */
    public LocalStore localStore() {
        return engine.store();
    }

    // ---------------- 档案（设备内多档案） ----------------

    /** 当前档案（设备内多档案的当前使用者）。 */
    public Profile currentProfile() {
        return profileStore.current();
    }

    /** 设备上的全部档案。 */
    public List<Profile> profiles() {
        return profileStore.profiles();
    }

    /** 当前档案是否有正在运行的番茄钟（切换档案前需要提示，避免计时状态落到别的档案）。 */
    public boolean isTimerRunning() {
        return state != null && state.timer != null && state.timer.isRunning();
    }

    /**
     * 切换档案：当前档案状态先落盘，再加载目标档案状态并全局刷新。
     * 业务状态与对等同步账本按档案分区存放，切换后目标档案看不到原档案的记录，
     * 原档案的数据也不会被覆盖。
     */
    public void switchProfile(final String profileId, final DoneCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (isTimerRunning()) {
                    postProfileDone(callback, false, appContext.getString(R.string.account_switch_running_message));
                    return;
                }
                try {
                    Profile target = profileStore.findById(profileId);
                    if (target == null) {
                        postProfileDone(callback, false, appContext.getString(R.string.account_profile_missing));
                        return;
                    }
                    synchronized (LocalStore.LOCK) {
                        // 当前档案状态落盘（触发惰性日切与惰性结算）
                        engine.request("GET", "/api/state", null);
                        engine.switchProfile(target.id);
                        profileStore.switchTo(target.id, Rules.isoFromMs(System.currentTimeMillis()));
                        Map<String, Object> res = engine.request("GET", "/api/state", null);
                        applyState(res);
                    }
                    // 前台服务跟随档案：目标档案没有运行中的计时时收起来
                    if (prefs.backgroundRing() && state != null && state.timer.isRunning()) {
                        PomodoroService.start(appContext);
                    } else {
                        PomodoroService.stop(appContext);
                    }
                    refreshReview();
                    postProfileDone(callback, true,
                            appContext.getString(R.string.account_profile_switched, target.nickname));
                } catch (RuleException e) {
                    postProfileDone(callback, false, e.getMessage() == null ? "" : e.getMessage());
                }
            }
        });
    }

    /** 新建档案（空数据起步）并切换过去。 */
    public void createProfile(final String nickname, final String avatarKey, final DoneCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (isTimerRunning()) {
                    postProfileDone(callback, false, appContext.getString(R.string.account_switch_running_message));
                    return;
                }
                try {
                    final Profile created = profileStore.createProfile(nickname, avatarKey,
                            Rules.isoFromMs(System.currentTimeMillis()));
                    synchronized (LocalStore.LOCK) {
                        engine.request("GET", "/api/state", null);
                        engine.switchProfile(created.id);
                        Map<String, Object> res = engine.request("GET", "/api/state", null);
                        applyState(res);
                    }
                    PomodoroService.stop(appContext);
                    refreshReview();
                    postProfileDone(callback, true,
                            appContext.getString(R.string.account_profile_created, created.nickname));
                } catch (RuleException e) {
                    postProfileDone(callback, false, e.getMessage() == null ? "" : e.getMessage());
                }
            }
        });
    }

    /** 重命名 / 改头像（档案 id 与创建时间不变）。 */
    public void updateProfile(final String profileId, final String nickname, final String avatarKey,
                              final DoneCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                Profile target = profileStore.findById(profileId);
                if (target == null) {
                    postProfileDone(callback, false, appContext.getString(R.string.account_profile_missing));
                    return;
                }
                boolean ok = profileStore.updateProfile(profileId, nickname, avatarKey,
                        Rules.isoFromMs(System.currentTimeMillis()));
                postProfileDone(callback, ok, appContext.getString(
                        ok ? R.string.account_profile_renamed : R.string.account_profile_update_failed,
                        target.nickname));
            }
        });
    }

    /** 档案操作的统一回调（主线程）。 */
    private void postProfileDone(final DoneCallback callback, final boolean ok, final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                notifyChanged();
                if (callback != null) {
                    callback.onDone(ok, message);
                } else if (!ok) {
                    for (Listener l : new ArrayList<Listener>(listeners)) {
                        l.onError(message);
                    }
                }
            }
        });
    }

    /** 同步范围文案：只同步当前档案的数据。 */
    public String syncScopeText() {
        return appContext.getString(R.string.sync_scope_current, currentProfile().nickname);
    }

    /** 显示用剩余秒数：running 时用 endsAt 与本机时间插值，paused 时用引擎给的 remainingSeconds。 */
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

    // ---------------- 本地请求 ----------------

    /** 读取完整状态（触发本地惰性日切与惰性结算） */
    public void refresh() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = engine.request("GET", "/api/state", null);
                    applyState(res);
                    handleRinging(res);
                    // /api/state 里没有记录表与统计：正常启动路径也必须拉一次回顾数据，
                    // 否则回顾页趋势图 / 日历绿点 / 往期专注分钟与反思页的预估误差恒为空或 0。
                    // refreshReview() 内部自己往 executor 排队，这里不持锁调用它。
                    refreshReview();
                    // 应用被系统杀掉后重启：从本机状态恢复计时并重新拉起前台服务
                    if (prefs.backgroundRing() && state != null && state.timer.isRunning()) {
                        PomodoroService.start(appContext);
                    }
                    postChanged(null);
                } catch (RuleException e) {
                    postError(e.getMessage());
                }
            }
        });
    }

    /** 拉取记录表与统计（回顾视图，全部本地计算） */
    public void refreshReview() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> rec = engine.request("GET", "/api/records", null);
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
                    Map<String, Object> st = engine.request("GET", "/api/stats", null);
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
                } catch (RuleException e) {
                    postError(e.getMessage());
                }
            }
        });
    }

    /** 写操作：本地引擎执行并落盘，成功后整体刷新返回的完整状态 */
    public void write(final String method, final String path, final Object body) {
        write(method, path, body, null);
    }

    /** 写操作（带成功回调，主线程）：失败仍走既有 onError 提示；onSuccess 在状态刷新并通知监听者之后调用 */
    public void write(final String method, final String path, final Object body, final WriteCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = engine.request(method, path, body);
                    applyState(res);
                    applyReview(res);
                    afterWrite(method, path);
                    postChanged(warningsOf(res));
                    if (callback != null) {
                        final AppState snapshot = state;
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                callback.onSuccess(snapshot);
                            }
                        });
                    }
                } catch (RuleException e) {
                    postError(e.getMessage());
                }
            }
        });
    }

    /** 写成功后的副作用：计时开始 / 结束要同步前台服务 */
    private void afterWrite(String method, String path) {
        if ("POST".equals(method) && "/api/timer/start".equals(path) && prefs.backgroundRing()) {
            PomodoroService.start(appContext);
        }
        if ("POST".equals(method) && "/api/timer/stop".equals(path)) {
            PomodoroService.stop(appContext);
        }
    }

    // ---------------- 导出 / 导入 / 重置 ----------------

    /** 导出本机状态 JSON（结构与 Windows state.json 同构）；回调在主线程。 */
    public void exportStateJson(final StateCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = engine.request("GET", "/api/state", null);
                    Map<String, Object> stateMap = Values.asMap(res.get("state"));
                    final String json = JsonWriter.write(
                            stateMap == null ? new LinkedHashMap<String, Object>() : stateMap);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onReady(json);
                        }
                    });
                } catch (RuleException e) {
                    final String message = e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onError(message);
                        }
                    });
                }
            }
        });
    }

    /** 导入本机状态（覆盖当前并重建同步基线）；校验失败不改动现有数据。回调在主线程。 */
    public void importStateJson(final String json, final DoneCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                Map<String, Object> parsed = BackupFiles.parseState(json);
                if (parsed == null) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onDone(false, appContext.getString(R.string.backup_import_invalid));
                        }
                    });
                    return;
                }
                try {
                    Map<String, Object> res = engine.importState(parsed);
                    applyState(res);
                    if (prefs.backgroundRing() && state != null && state.timer.isRunning()) {
                        PomodoroService.start(appContext);
                    } else {
                        PomodoroService.stop(appContext);
                    }
                    postChanged(null);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onDone(true, appContext.getString(R.string.backup_import_done));
                        }
                    });
                } catch (RuleException e) {
                    final String message = e.getMessage() == null ? "" : e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onDone(false, appContext.getString(R.string.backup_import_failed, message));
                        }
                    });
                }
            }
        });
    }

    /** 重置本机数据（清空状态与账本，保留本地账号与同步设置）；回调在主线程。 */
    public void resetLocalData(final DoneCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = engine.resetLocalData();
                    applyState(res);
                    PomodoroService.stop(appContext);
                    postChanged(null);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onDone(true, appContext.getString(R.string.account_reset_done));
                        }
                    });
                } catch (RuleException e) {
                    final String message = e.getMessage() == null ? "" : e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onDone(false, message);
                        }
                    });
                }
            }
        });
    }

    private void applyState(Map<String, Object> res) {
        Object s = res.get("state");
        if (s instanceof Map) {
            // 只保留解析后的强类型状态：原来的 rawState 只写不读（死字段），故删除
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

    // ---------------- 轮询（本地惰性结算） ----------------

    private void pollOnce() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> res = engine.request("GET", "/api/timer/state", null);
                    applyState(res);
                    handleRinging(res);
                    postChanged(null);
                } catch (RuleException e) {
                    // 本地读失败静默重试
                }
            }
        });
    }

    /** 响铃：本地提示音 + 回执 ack + 专注钟结束后自动进入休息 */
    private void handleRinging(Map<String, Object> res) {
        Object raw = res.get("timer");
        if (!(raw instanceof Map)) {
            Object st = res.get("state");
            if (st instanceof Map) raw = castMap(st).get("timer");
        }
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
                notifyNotice(longBreak
                        ? appContext.getString(R.string.today_long_break_started, minutes)
                        : appContext.getString(R.string.today_short_break_started, minutes));
            }
        }, 1200L);
    }

    private void playBell() {
        if (state == null || state.settings == null || !state.settings.soundEnabled) return;
        try {
            Uri uri = RingtoneStore.resolve(appContext);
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
                    StringBuilder sb = new StringBuilder(appContext.getString(R.string.notice_warn_prefix));
                    for (String w : warnings) {
                        if (sb.length() > appContext.getString(R.string.notice_warn_prefix).length()) sb.append('\n');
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

    /**
     * 只有 running 时才每秒轮询本地计时状态；应用退到后台（foreground == false）时暂停轮询，
     * 回前台由 resume() 重新拉起。前台服务 PomodoroService 自己独立轮询，后台响铃不受影响。
     */
    private void updatePolling() {
        boolean running = (state != null) && state.timer.isRunning();
        boolean shouldRun = running && foreground;
        if (shouldRun && !polling) {
            polling = true;
            main.post(pollTick);
        } else if (!shouldRun && polling) {
            polling = false;
            main.removeCallbacks(pollTick);
        }
    }

    // ---------------- 对等局域网同步（手机发起，连接电脑端监听端口） ----------------

    /** 同步状态完整文案（同步子页） */
    public String syncStatus() {
        String at = engine.store().lastSyncAt();
        if (!prefs.hasSavedServer()) {
            if (at.isEmpty()) return appContext.getString(R.string.sync_status_local);
            return appContext.getString(R.string.sync_status_local_synced, at);
        }
        String server = prefs.server();
        if (at.isEmpty()) return appContext.getString(R.string.sync_status_remote_pending, server);
        return appContext.getString(R.string.sync_status_remote_synced, server, at);
    }

    /** 同步状态摘要（设置页行内） */
    public String syncSummary() {
        if (!prefs.hasSavedServer()) {
            return appContext.getString(R.string.settings_sync_summary_local);
        }
        String server = prefs.server();
        String at = engine.store().lastSyncAt();
        if (at.isEmpty()) return appContext.getString(R.string.settings_sync_summary_remote, server);
        return appContext.getString(R.string.settings_sync_summary_synced, server, at);
    }

    /** 向电脑端发起对等局域网同步：取本机快照 → 锁外网络交换 → 锁内合并写回。 */
    public void pullChanges() {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (syncing) return;
                if (!prefs.hasSavedServer()) {
                    postError(appContext.getString(R.string.sync_need_server_first));
                    return;
                }
                String server = prefs.server();
                syncing = true;
                try {
                    Map<String, Object> local = engine.snapshotForSync();
                    PeerSyncClient client = new PeerSyncClient(server, prefs.token());
                    Map<String, Object> merged = client.sync(local);
                    engine.applyPeerSnapshot(merged);
                    Map<String, Object> res = engine.request("GET", "/api/state", null);
                    applyState(res);
                    handleRinging(res);
                    postSynced();
                } catch (RuleException e) {
                    postError(e.getMessage());
                } catch (ApiException e) {
                    postError(e.getMessage());
                } catch (RuntimeException e) {
                    postError("同步失败：" + (e.getMessage() == null ? e.toString() : e.getMessage()));
                } finally {
                    syncing = false;
                }
            }
        });
    }

    private void postSynced() {
        main.post(new Runnable() {
            @Override
            public void run() {
                updatePolling();
                notifyChanged();
                notifyNotice(appContext.getString(R.string.sync_synced));
            }
        });
    }

    /**
     * 响铃的统一入口（前台轮询与前台服务共用）：用 settled.at 去重，保证 ack 只发生一次。
     * 判定用 compareAndSet 原子完成「读-改-写」：同一时刻只有一个线程能把闸门从旧值
     * 推进到新的 settled.at，避免两个线程同时通过 check-then-act 造成重复 ack / 重复播铃。
     */
    public void notifyRung(String settledAt, String kind) {
        if (settledAt == null || settledAt.isEmpty()) return;
        while (true) {
            String prev = lastRungAt.get();
            if (settledAt.equals(prev)) return; // 别的线程已经处理过这次响铃
            if (lastRungAt.compareAndSet(prev, settledAt)) {
                onRung(kind);
                return;
            }
            // CAS 失败：闸门已被别的线程改动，重新读一次再判断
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
