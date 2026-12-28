package com.xy.promisepromise.account;

import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本地档案模型（纯 Java，不依赖 Android）：
 * 稳定 id / 昵称 / 头像色键 / 创建时间 / 最近使用时间 / 是否完成首次引导。
 * 一个设备可有多个档案，每个档案对应一份完全独立的业务状态与同步账本分区，
 * 因此档案索引只保存在设备本地的账号文件里，不进入业务状态与同步账本。
 */
public final class Profile {

    public static final String DEFAULT_NICKNAME = "番茄同学";
    public static final int MAX_NICKNAME_LENGTH = 20;

    public static final String AVATAR_TOMATO = "tomato";
    public static final String AVATAR_OK = "ok";
    public static final String AVATAR_INK = "ink";
    public static final String[] AVATAR_KEYS = { AVATAR_TOMATO, AVATAR_OK, AVATAR_INK };

    /** 档案 id：稳定唯一，作为业务状态与同步账本的分区依据；空串表示尚未落库的临时档案。 */
    public final String id;
    public final String nickname;
    public final String avatarKey;
    public final String createdAt;
    /** 最近使用时间（ISO）：档案列表排序与「最近使用」展示用。 */
    public final String lastUsedAt;
    public final boolean onboarded;

    public Profile(String nickname, String avatarKey, String createdAt, boolean onboarded) {
        this("", nickname, avatarKey, createdAt, "", onboarded);
    }

    public Profile(String id, String nickname, String avatarKey, String createdAt,
                   String lastUsedAt, boolean onboarded) {
        this.id = sanitizeId(id);
        this.nickname = sanitizeNickname(nickname);
        this.avatarKey = sanitizeAvatarKey(avatarKey);
        this.createdAt = createdAt == null ? "" : createdAt.trim();
        this.lastUsedAt = lastUsedAt == null ? "" : lastUsedAt.trim();
        this.onboarded = onboarded;
    }

    /** 全新本地档案（默认昵称 / 番茄红 / 未引导）。 */
    public static Profile fresh(String nowIso) {
        return new Profile("", DEFAULT_NICKNAME, AVATAR_TOMATO, nowIso, "", false);
    }

    public Profile withNickname(String value) {
        return new Profile(id, value, avatarKey, createdAt, lastUsedAt, onboarded);
    }

    public Profile withAvatarKey(String value) {
        return new Profile(id, nickname, value, createdAt, lastUsedAt, onboarded);
    }

    public Profile withCreatedAt(String value) {
        return new Profile(id, nickname, avatarKey, value, lastUsedAt, onboarded);
    }

    public Profile withOnboarded(boolean value) {
        return new Profile(id, nickname, avatarKey, createdAt, lastUsedAt, value);
    }

    public Profile withId(String value) {
        return new Profile(value, nickname, avatarKey, createdAt, lastUsedAt, onboarded);
    }

    public Profile withLastUsedAt(String value) {
        return new Profile(id, nickname, avatarKey, createdAt, value, onboarded);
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

    /** id 规范化：只保留字母数字与下划线，保证派生出的存储键名干净可控。 */
    public static String sanitizeId(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean keep = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z') || c == '_';
            sb.append(keep ? c : '_');
        }
        return sb.toString();
    }

    /** 生成档案 id：时间戳 + 序号（同一时刻多次新建也不会撞号）。 */
    public static String newId(String nowIso, int seq) {
        String stamp = sanitizeId(nowIso == null ? "" : nowIso);
        if (stamp.isEmpty()) stamp = "0";
        return "p_" + stamp + "_" + (seq < 1 ? 1 : seq);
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
        out.put("id", id);
        out.put("nickname", nickname);
        out.put("avatarKey", avatarKey);
        out.put("createdAt", createdAt);
        out.put("lastUsedAt", lastUsedAt);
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
            return fromMap(Json.parseObject(raw));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 从字段映射构造档案；一个已知字段都不存在时返回 null（调用方回退默认档案）。
     * 缺 id 的条目在档案索引里会被跳过（分区键依赖 id）。
     */
    public static Profile fromMap(Map<String, Object> obj) {
        if (obj == null) return null;
        boolean known = obj.containsKey("id") || obj.containsKey("nickname")
                || obj.containsKey("avatarKey") || obj.containsKey("createdAt")
                || obj.containsKey("lastUsedAt") || obj.containsKey("onboarded");
        if (!known) return null;
        return new Profile(
                Values.str(obj, "id", ""),
                Values.str(obj, "nickname", DEFAULT_NICKNAME),
                Values.str(obj, "avatarKey", AVATAR_TOMATO),
                Values.str(obj, "createdAt", ""),
                Values.str(obj, "lastUsedAt", ""),
                Values.truthy(obj.get("onboarded")));
    }
}
