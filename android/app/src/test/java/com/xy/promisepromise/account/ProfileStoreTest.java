package com.xy.promisepromise.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.local.LocalStore;

import org.junit.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 本地账号存储：默认值、昵称规范化、引导标记、损坏容错，以及与业务状态 / 同步账本的键空间隔离。
 */
public class ProfileStoreTest {

    private static final class Mem implements ProfileStore.Persistence {
        String value = "";

        @Override
        public String load() {
            return value;
        }

        @Override
        public void save(String v) {
            value = v == null ? "" : v;
        }
    }

    @Test
    public void 默认账号使用默认昵称与番茄红且未引导() {
        Profile p = new ProfileStore(new Mem()).load();
        assertEquals(Profile.DEFAULT_NICKNAME, p.nickname);
        assertEquals(Profile.AVATAR_TOMATO, p.avatarKey);
        assertFalse(p.onboarded);
        assertFalse(p.createdAt.isEmpty());
    }

    @Test
    public void 昵称去首尾空白空值回退默认且最多二十字符() {
        assertEquals("番茄同学", ProfileStore.sanitizeNickname("   "));
        assertEquals("番茄同学", ProfileStore.sanitizeNickname(null));
        assertEquals("小明", ProfileStore.sanitizeNickname("  小明  "));
        String longName = "一二三四五六七八九十一二三四五六七八九十多出来的";
        String sanitized = ProfileStore.sanitizeNickname(longName);
        assertEquals(Profile.MAX_NICKNAME_LENGTH, sanitized.codePointCount(0, sanitized.length()));
        assertEquals("一二三四五六七八九十一二三四五六七八九十", sanitized);
    }

    @Test
    public void 保存后重开仍存在且引导标记可切换() {
        Mem mem = new Mem();
        ProfileStore store = new ProfileStore(mem);
        Profile saved = store.save(Profile.fresh("2026-12-03T02:00:00.000Z")
                .withNickname("小明").withAvatarKey(Profile.AVATAR_OK).withOnboarded(true));
        assertTrue(saved.onboarded);

        Profile reloaded = new ProfileStore(mem).load();
        assertEquals("小明", reloaded.nickname);
        assertEquals(Profile.AVATAR_OK, reloaded.avatarKey);
        assertTrue(reloaded.onboarded);
        assertEquals("2026-12-03T02:00:00.000Z", reloaded.createdAt);
    }

    @Test
    public void 损坏或缺省内容回退默认不抛出() {
        Mem mem = new Mem();
        mem.value = "{坏掉的 json";
        Profile p = new ProfileStore(mem).load();
        assertEquals(Profile.DEFAULT_NICKNAME, p.nickname);
        assertFalse(p.onboarded);

        mem.value = "[]";
        Profile p2 = new ProfileStore(mem).load();
        assertEquals(Profile.DEFAULT_NICKNAME, p2.nickname);

        mem.value = "{\"nickname\":\"\",\"avatarKey\":\"unknown\"}";
        Profile p3 = new ProfileStore(mem).load();
        assertEquals(Profile.DEFAULT_NICKNAME, p3.nickname);
        assertEquals(Profile.AVATAR_TOMATO, p3.avatarKey);
        assertFalse(p3.createdAt.isEmpty());
    }

    @Test
    public void 加入天数按自然日计算且最少一天() {
        Profile p = Profile.fresh("2026-12-20T02:00:00.000Z");
        assertEquals(1, p.joinedDays(LocalDate.of(2026, 12, 20)));
        assertEquals(4, p.joinedDays(LocalDate.of(2026, 12, 23)));
        assertEquals(1, p.joinedDays(LocalDate.of(2026, 12, 19)));
        assertEquals(1, Profile.fresh("bad-date").joinedDays(LocalDate.of(2026, 12, 23)));
    }

    @Test
    public void 账号存储与本地状态账本文件隔离() {
        final Map<String, Map<String, String>> files = new HashMap<String, Map<String, String>>();
        final ProfileStore store = new ProfileStore(new ProfileStore.Persistence() {
            @Override
            public String load() {
                return get(files, "pomodoro_promise_account", "profile_json");
            }

            @Override
            public void save(String value) {
                put(files, "pomodoro_promise_account", "profile_json", value);
            }
        });
        final LocalStore local = new LocalStore(new LocalStore.Persistence() {
            @Override
            public String load() {
                return get(files, "pomodoro_promise_local", "state_json");
            }

            @Override
            public void save(String value) {
                put(files, "pomodoro_promise_local", "state_json", value);
            }

            @Override
            public String loadMeta(String key) {
                return get(files, "pomodoro_promise_local", key);
            }

            @Override
            public void saveMeta(String key, String value) {
                put(files, "pomodoro_promise_local", key, value);
            }

            @Override
            public void clear() {
                files.remove("pomodoro_promise_local");
            }
        });

        store.save(Profile.fresh("2026-12-03T02:00:00.000Z").withNickname("小明").withOnboarded(true));

        Map<String, String> localFile = files.get("pomodoro_promise_local");
        assertFalse(localFile != null && localFile.containsKey("state_json"));
        assertFalse(localFile != null && localFile.containsKey("peer_ledger"));
        assertNull(local.loadState());

        // 写入本机状态与同步账本也不会碰账号文件
        Map<String, Object> st = new HashMap<String, Object>();
        st.put("version", 1L);
        local.saveState(st);
        local.saveMeta("peer_ledger", "{}");
        Map<String, String> accountFile = files.get("pomodoro_promise_account");
        assertEquals(1, accountFile.size());
        assertTrue(accountFile.containsKey("profile_json"));
        assertFalse(accountFile.containsKey("state_json"));
        assertFalse(accountFile.containsKey("peer_ledger"));
        assertEquals("小明", store.load().nickname);
    }

    private static String get(Map<String, Map<String, String>> files, String file, String key) {
        Map<String, String> m = files.get(file);
        String v = m == null ? null : m.get(key);
        return v == null ? "" : v;
    }

    private static void put(Map<String, Map<String, String>> files, String file, String key, String value) {
        Map<String, String> m = files.get(file);
        if (m == null) {
            m = new HashMap<String, String>();
            files.put(file, m);
        }
        m.put(key, value == null ? "" : value);
    }
}
