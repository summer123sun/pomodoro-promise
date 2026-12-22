package com.xy.promisepromise.account;

import android.content.Context;
import android.content.SharedPreferences;

import com.xy.promisepromise.engine.Rules;

/**
 * 本地账号持久化：独立 SharedPreferences 文件 {@value #FILE}。
 * 与业务状态（pomodoro_promise_local / state_json / peer_ledger）以及同步设置（pomodoro_promise）
 * 完全隔离，不参与对等同步。
 */
public final class ProfileStore {

    public static final String FILE = "pomodoro_promise_account";

    private static final String KEY_PROFILE = "profile_json";

    /** 存储抽象（纯 Java 接口，便于 JVM 单测）。 */
    public interface Persistence {
        String load();

        void save(String value);
    }

    private final Persistence persistence;

    public ProfileStore(Context context) {
        this(new PrefsPersistence(context));
    }

    public ProfileStore(Persistence persistence) {
        this.persistence = persistence;
    }

    /** 读取本地账号；缺失 / 损坏时回退默认值（不抛出）。 */
    public Profile load() {
        String now = Rules.isoFromMs(System.currentTimeMillis());
        Profile parsed = Profile.parseOrNull(persistence.load());
        if (parsed == null) return Profile.fresh(now);
        if (parsed.createdAt.isEmpty()) return parsed.withCreatedAt(now);
        return parsed;
    }

    /** 写入本地账号（昵称 / 头像键 / 创建时间先规范化），返回规范化后的账号。 */
    public Profile save(Profile profile) {
        String now = Rules.isoFromMs(System.currentTimeMillis());
        Profile clean = (profile == null) ? Profile.fresh(now) : profile;
        if (clean.createdAt.isEmpty()) clean = clean.withCreatedAt(now);
        persistence.save(clean.toJsonText());
        return clean;
    }

    /** 昵称规范化入口（供界面与测试复用）。 */
    public static String sanitizeNickname(String raw) {
        return Profile.sanitizeNickname(raw);
    }

    private static final class PrefsPersistence implements Persistence {
        private final SharedPreferences sp;

        PrefsPersistence(Context context) {
            this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        }

        @Override
        public String load() {
            String v = sp.getString(KEY_PROFILE, "");
            return v == null ? "" : v;
        }

        @Override
        public void save(String value) {
            sp.edit().putString(KEY_PROFILE, value == null ? "" : value).commit();
        }
    }
}
