package com.xy.promisepromise.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 局域网同步的电脑端地址、配对令牌与后台响铃开关的本地持久化（仅保存在本机）。
 * 使用独立 SharedPreferences 文件 pomodoro_promise，不参与同步账本。
 */
public final class Prefs {

    /** 默认局域网地址（用户自填；不能用 localhost，手机访问不到电脑本机回环） */
    public static final String DEFAULT_SERVER = "http://192.168.1.100:3017";

    private static final String FILE = "pomodoro_promise";
    private static final String KEY_SERVER = "pp_server";
    private static final String KEY_TOKEN = "pp_token";
    /** 后台响铃开关（SPEC §14.12） */
    private static final String KEY_BACKGROUND_RING = "pp_background_ring";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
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
        String t = sp.getString(KEY_TOKEN, "");
        return (t == null) ? "" : t.trim();
    }

    public void setToken(String token) {
        sp.edit().putString(KEY_TOKEN, (token == null) ? "" : token.trim()).apply();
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
