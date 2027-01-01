package com.xy.promisepromise.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 局域网同步的电脑端地址、配对令牌与后台响铃开关的本地持久化（仅保存在本机）。
 *
 * 文件拆分（备份安全）：
 *  - pomodoro_promise：电脑端地址 + 后台响铃开关，都不是密钥，可以正常随备份迁移；
 *  - pomodoro_promise_peer：只存配对令牌（密钥级），备份规则里被显式排除，
 *    避免云备份 / 换机迁移把令牌带到别的设备；
 *  - 老版本把令牌写在 pomodoro_promise 的 pp_token 里，这里做一次性兼容读取并迁移到新文件。
 */
public final class Prefs {

    /** 默认局域网地址（用户自填；不能用 localhost，手机访问不到电脑本机回环） */
    public static final String DEFAULT_SERVER = "http://192.168.1.100:3017";

    /** 业务设置文件（地址 / 后台响铃开关）：不是密钥，允许随备份迁移。 */
    private static final String FILE = "pomodoro_promise";
    private static final String KEY_SERVER = "pp_server";
    /** 老版本令牌键：仅用于一次性兼容读取，新令牌不再写回这里。 */
    private static final String LEGACY_KEY_TOKEN = "pp_token";
    /** 令牌独立文件（只存配对令牌）：备份规则把它排除，见 res/xml/backup_rules.xml。 */
    private static final String TOKEN_FILE = "pomodoro_promise_peer";
    private static final String KEY_TOKEN = "pp_token";
    /** 后台响铃开关（SPEC §14.12） */
    private static final String KEY_BACKGROUND_RING = "pp_background_ring";

    private final SharedPreferences sp;
    private final SharedPreferences tokenSp;

    public Prefs(Context context) {
        Context app = context.getApplicationContext();
        this.sp = app.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        this.tokenSp = app.getSharedPreferences(TOKEN_FILE, Context.MODE_PRIVATE);
    }

    public String server() {
        return normalizeUrl(sp.getString(KEY_SERVER, DEFAULT_SERVER));
    }

    public void setServer(String url) {
        sp.edit().putString(KEY_SERVER, normalizeUrl(url)).apply();
    }

    /** 是否已经保存过电脑端地址（未保存时仅显示默认占位地址，不视为已配对）。 */
    public boolean hasSavedServer() {
        String v = sp.getString(KEY_SERVER, "");
        return v != null && !v.trim().isEmpty();
    }

    public String token() {
        // 新文件里已经有键（哪怕值为空）就直接用，不再看老文件，避免用户清空令牌后又被老值顶回来
        if (tokenSp.contains(KEY_TOKEN)) {
            String t = tokenSp.getString(KEY_TOKEN, "");
            return (t == null) ? "" : t.trim();
        }
        // 一次性兼容：老版本把令牌存在 pomodoro_promise 里，这里读出来写进新文件，
        // 并把老键删掉 —— 老文件是允许备份的，留着不删等于令牌照旧能被备份带走。
        String legacy = sp.getString(LEGACY_KEY_TOKEN, "");
        if (legacy != null && !legacy.trim().isEmpty()) {
            tokenSp.edit().putString(KEY_TOKEN, legacy.trim()).apply();
            sp.edit().remove(LEGACY_KEY_TOKEN).apply();
            return legacy.trim();
        }
        return "";
    }

    public void setToken(String token) {
        tokenSp.edit().putString(KEY_TOKEN, (token == null) ? "" : token.trim()).apply();
    }

    /** 是否启用后台响铃（前台服务常驻通知 + 到点响铃） */
    public boolean backgroundRing() {
        return sp.getBoolean(KEY_BACKGROUND_RING, true);
    }

    public void setBackgroundRing(boolean enabled) {
        sp.edit().putBoolean(KEY_BACKGROUND_RING, enabled).apply();
    }

    /** 去掉首尾空白与结尾斜杠 */
    public static String normalizeUrl(String url) {
        String u = (url == null) ? "" : url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }
}
