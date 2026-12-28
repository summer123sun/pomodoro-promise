package com.xy.promisepromise.account;

import android.content.Context;
import android.content.SharedPreferences;

import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地账号与档案索引持久化：独立 SharedPreferences 文件 {@value #FILE}。
 * 档案索引（档案列表 + 当前档案 + 旧数据迁移标记）与账号写在同一个键上，
 * 保持「账号文件只有一个键」的既有语义不变；设备级同步设置仍在另一个文件里，保持全局。
 * 档案只存在设备本地，不进入业务状态与对等同步账本。
 */
public final class ProfileStore {

    public static final String FILE = "pomodoro_promise_account";

    private static final String KEY_PROFILE = "profile_json";

    /** 档案索引字段（写在 profile_json 文档内，与旧字段同级）。 */
    private static final String FIELD_PROFILES = "profiles";
    private static final String FIELD_CURRENT = "currentProfileId";
    private static final String FIELD_MIGRATED = "profilesMigrated";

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

    /** 读取账号文档；解析失败时回退空文档（不抛出）。 */
    private Map<String, Object> readDoc() {
        String raw = persistence.load();
        if (raw == null || raw.trim().isEmpty()) return new LinkedHashMap<String, Object>();
        try {
            return Json.parseObject(raw);
        } catch (RuntimeException e) {
            return new LinkedHashMap<String, Object>();
        }
    }

    /** 档案列表（按创建顺序；缺 id 的条目跳过，因为分区键依赖 id）。 */
    public List<Profile> profiles() {
        List<Profile> out = new ArrayList<Profile>();
        Object raw = readDoc().get(FIELD_PROFILES);
        if (!(raw instanceof List)) return out;
        for (Object o : (List<?>) raw) {
            if (!(o instanceof Map)) continue;
            Profile p = Profile.fromMap(castMap(o));
            if (p == null || p.id.isEmpty()) continue;
            out.add(p);
        }
        return out;
    }

    /** 当前档案 id（空串表示设备上还没有档案）。 */
    public String currentProfileId() {
        String id = Values.str(readDoc(), FIELD_CURRENT, "");
        if (!id.isEmpty()) return id;
        List<Profile> list = profiles();
        return list.isEmpty() ? "" : list.get(0).id;
    }

    /** 当前档案（没有档案时回退默认档案，不抛出）。 */
    public Profile current() {
        List<Profile> list = profiles();
        String id = currentProfileId();
        for (Profile p : list) {
            if (p.id.equals(id)) return p;
        }
        if (!list.isEmpty()) return list.get(0);
        return load();
    }

    /** 按 id 查找档案；找不到返回 null。 */
    public Profile findById(String profileId) {
        if (profileId == null || profileId.isEmpty()) return null;
        for (Profile p : profiles()) {
            if (p.id.equals(profileId)) return p;
        }
        return null;
    }

    /** 读取本地账号；缺失 / 损坏时回退默认值（不抛出）。 */
    public Profile load() {
        String now = Rules.isoFromMs(System.currentTimeMillis());
        List<Profile> list = profiles();
        if (!list.isEmpty()) {
            String id = currentProfileId();
            for (Profile p : list) {
                if (p.id.equals(id)) return normalize(p, now);
            }
            return normalize(list.get(0), now);
        }
        Profile legacy = Profile.fromMap(readDoc());
        if (legacy == null) return Profile.fresh(now);
        return normalize(legacy, now);
    }

    /** 写入本地账号（昵称 / 头像键 / 创建时间先规范化），返回规范化后的账号。 */
    public Profile save(Profile profile) {
        String now = Rules.isoFromMs(System.currentTimeMillis());
        Profile clean = (profile == null) ? Profile.fresh(now) : profile;
        if (clean.createdAt.isEmpty()) clean = clean.withCreatedAt(now);
        Map<String, Object> doc = readDoc();
        List<Profile> list = profiles();
        String currentId = currentProfileId();
        String id = clean.id.isEmpty() ? currentId : clean.id;
        if (id.isEmpty()) id = Profile.newId(now, list.size() + 1);
        Profile entry = new Profile(id, clean.nickname, clean.avatarKey,
                clean.createdAt, clean.lastUsedAt.isEmpty() ? now : clean.lastUsedAt, clean.onboarded);
        List<Profile> next = new ArrayList<Profile>();
        boolean replaced = false;
        for (Profile p : list) {
            if (p.id.equals(id)) {
                next.add(entry);
                replaced = true;
            } else {
                next.add(p);
            }
        }
        if (!replaced) next.add(entry);
        writeDoc(doc, next, entry.id);
        return entry;
    }

    /**
     * 确保设备上至少有一个默认档案：把旧版单账号（昵称 / 头像 / 创建时间 / 引导标记）
     * 收进档案索引，作为升级迁移的落点。已存在档案时不做任何改动（幂等）。
     * 返回默认档案 id；设备上既没有旧账号也没有档案时返回空串（不产生空档案噪音）。
     */
    public String ensureDefaultProfile(String nowIso) {
        List<Profile> list = profiles();
        if (!list.isEmpty()) return currentProfileId();
        Profile legacy = Profile.fromMap(readDoc());
        if (legacy == null) return "";
        String id = Profile.newId(nowIso, 1);
        Profile entry = new Profile(id, legacy.nickname, legacy.avatarKey,
                legacy.createdAt.isEmpty() ? nowIso : legacy.createdAt,
                legacy.lastUsedAt.isEmpty() ? nowIso : legacy.lastUsedAt,
                legacy.onboarded);
        List<Profile> next = new ArrayList<Profile>();
        next.add(entry);
        writeDoc(readDoc(), next, entry.id);
        return entry.id;
    }

    /** 新建档案（空数据起步）并切为当前档案；新档案视为已完成引导，不再重复新手引导。 */
    public Profile createProfile(String nickname, String avatarKey, String nowIso) {
        Map<String, Object> doc = readDoc();
        List<Profile> list = profiles();
        Profile entry = new Profile(Profile.newId(nowIso, list.size() + 1),
                Profile.sanitizeNickname(nickname), Profile.sanitizeAvatarKey(avatarKey),
                nowIso, nowIso, true);
        List<Profile> next = new ArrayList<Profile>(list);
        next.add(entry);
        writeDoc(doc, next, entry.id);
        return entry;
    }

    /** 切换当前档案（同时刷新最近使用时间）。 */
    public boolean switchTo(String profileId, String nowIso) {
        if (profileId == null || profileId.isEmpty()) return false;
        Map<String, Object> doc = readDoc();
        List<Profile> list = profiles();
        boolean found = false;
        List<Profile> next = new ArrayList<Profile>();
        for (Profile p : list) {
            if (p.id.equals(profileId)) {
                next.add(p.withLastUsedAt(nowIso));
                found = true;
            } else {
                next.add(p);
            }
        }
        if (!found) return false;
        writeDoc(doc, next, profileId);
        return true;
    }

    /** 重命名 / 改头像（不影响 id 与创建时间）。 */
    public boolean updateProfile(String profileId, String nickname, String avatarKey, String nowIso) {
        if (profileId == null || profileId.isEmpty()) return false;
        Map<String, Object> doc = readDoc();
        List<Profile> list = profiles();
        boolean found = false;
        List<Profile> next = new ArrayList<Profile>();
        for (Profile p : list) {
            if (p.id.equals(profileId)) {
                next.add(p.withNickname(nickname).withAvatarKey(avatarKey).withLastUsedAt(nowIso));
                found = true;
            } else {
                next.add(p);
            }
        }
        if (!found) return false;
        writeDoc(doc, next, currentProfileId());
        return true;
    }

    /** 旧数据迁移是否已完成（档案分区建立后置位，保证迁移幂等）。 */
    public boolean profilesMigrated() {
        return Values.truthy(readDoc().get(FIELD_MIGRATED));
    }

    /** 标记旧数据迁移已完成。 */
    public void markMigrated() {
        Map<String, Object> doc = readDoc();
        doc.put(FIELD_MIGRATED, Boolean.TRUE);
        persistence.save(JsonWriter.write(doc));
    }

    /** 昵称规范化入口（供界面与测试复用）。 */
    public static String sanitizeNickname(String raw) {
        return Profile.sanitizeNickname(raw);
    }

    /** 写回档案索引文档，并同步顶层旧字段镜像（老版本读取路径保持可用）。 */
    private void writeDoc(Map<String, Object> doc, List<Profile> list, String currentId) {
        List<Object> arr = new ArrayList<Object>();
        Profile current = null;
        for (Profile p : list) {
            arr.add(p.toJson());
            if (p.id.equals(currentId)) current = p;
        }
        doc.put(FIELD_PROFILES, arr);
        doc.put(FIELD_CURRENT, currentId);
        if (current != null) {
            doc.put("nickname", current.nickname);
            doc.put("avatarKey", current.avatarKey);
            doc.put("createdAt", current.createdAt);
            doc.put("onboarded", Boolean.valueOf(current.onboarded));
        }
        persistence.save(JsonWriter.write(doc));
    }

    private static Profile normalize(Profile p, String now) {
        Profile out = p;
        if (out.createdAt.isEmpty()) out = out.withCreatedAt(now);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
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
