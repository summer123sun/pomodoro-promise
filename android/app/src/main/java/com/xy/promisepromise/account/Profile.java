package com.xy.promisepromise.account;

import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本地账号模型（纯 Java，不依赖 Android）：
 * 昵称 / 头像色键 / 创建时间 / 是否完成首次引导。
 * 仅保存在设备本地的独立 SharedPreferences 文件里，不进入业务状态与同步账本。
 */
public final class Profile {

    public static final String DEFAULT_NICKNAME = "番茄同学";
    public static final int MAX_NICKNAME_LENGTH = 20;

    public static final String AVATAR_TOMATO = "tomato";
    public static final String AVATAR_OK = "ok";
    public static final String AVATAR_INK = "ink";
    public static final String[] AVATAR_KEYS = { AVATAR_TOMATO, AVATAR_OK, AVATAR_INK };

    public final String nickname;
    public final String avatarKey;
    public final String createdAt;
    public final boolean onboarded;

    public Profile(String nickname, String avatarKey, String createdAt, boolean onboarded) {
        this.nickname = sanitizeNickname(nickname);
        this.avatarKey = sanitizeAvatarKey(avatarKey);
        this.createdAt = createdAt == null ? "" : createdAt.trim();
        this.onboarded = onboarded;
    }

    /** 全新本地账号（默认昵称 / 番茄红 / 未引导）。 */
    public static Profile fresh(String nowIso) {
        return new Profile(DEFAULT_NICKNAME, AVATAR_TOMATO, nowIso, false);
    }

    public Profile withNickname(String value) {
        return new Profile(value, avatarKey, createdAt, onboarded);
    }

    public Profile withAvatarKey(String value) {
        return new Profile(nickname, value, createdAt, onboarded);
    }

    public Profile withCreatedAt(String value) {
        return new Profile(nickname, avatarKey, value, onboarded);
    }

    public Profile withOnboarded(boolean value) {
        return new Profile(nickname, avatarKey, createdAt, value);
    }

    /** 昵称规范化：去首尾空白，空值回退默认昵称，最多 20 个字符（按 code point 截断）。 */
    public static String sanitizeNickname(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return DEFAULT_NICKNAME;
        int count = s.codePointCount(0, s.length());
        if (count > MAX_NICKNAME_LENGTH) {
            return s.substring(0, s.offsetByCodePoints(0, MAX_NICKNAME_LENGTH));
        }
        return s;
    }

    /** 头像色键规范化：未知值回退番茄红。 */
    public static String sanitizeAvatarKey(String raw) {
        String key = raw == null ? "" : raw.trim();
        for (String allowed : AVATAR_KEYS) {
            if (allowed.equals(key)) return key;
        }
        return AVATAR_TOMATO;
    }

    /** 加入天数：按 createdAt 的本地自然日计算，最少 1 天。 */
    public int joinedDays(LocalDate today) {
        if (today == null) return 1;
        LocalDate start = parseDate(createdAt);
        if (start == null) return 1;
        long days = ChronoUnit.DAYS.between(start, today) + 1L;
        return days < 1L ? 1 : (int) days;
    }

    private static LocalDate parseDate(String iso) {
        if (iso == null || iso.length() < 10) return null;
        try {
            return LocalDate.parse(iso.substring(0, 10));
        } catch (RuntimeException e) {
            return null;
        }
    }

    public Map<String, Object> toJson() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("nickname", nickname);
        out.put("avatarKey", avatarKey);
        out.put("createdAt", createdAt);
        out.put("onboarded", Boolean.valueOf(onboarded));
        return out;
    }

    public String toJsonText() {
        return JsonWriter.write(toJson());
    }

    /** 解析账号 JSON；缺字段按默认值补齐，损坏内容返回 null（调用方回退默认账号）。 */
    public static Profile parseOrNull(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            Map<String, Object> obj = Json.parseObject(raw);
            return new Profile(
                    Values.str(obj, "nickname", DEFAULT_NICKNAME),
                    Values.str(obj, "avatarKey", AVATAR_TOMATO),
                    Values.str(obj, "createdAt", ""),
                    Values.truthy(obj.get("onboarded")));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
