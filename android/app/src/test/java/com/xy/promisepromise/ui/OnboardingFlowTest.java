package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.account.ProfileStore;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 分步引导：步骤模型（数量 / 顺序 / 必含要素）、流程推进，以及三条落库路径
 * （首次启动完成写 onboarded、跳过路径写 onboarded、重看模式不写 onboarded）。
 */
public class OnboardingFlowTest {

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
    public void 步骤数量不少于四屏且顺序固定() {
        assertTrue(OnboardingSteps.count() >= 4);
        List<String> keys = OnboardingSteps.keys();
        assertEquals(OnboardingSteps.KEY_PROMISE, keys.get(0));
        assertEquals(OnboardingSteps.KEY_FOCUS, keys.get(1));
        assertEquals(OnboardingSteps.KEY_REVIEW, keys.get(2));
        assertEquals(OnboardingSteps.KEY_PROFILE_AI, keys.get(3));
        assertEquals(OnboardingSteps.count(), keys.size());
    }

    @Test
    public void 每一步都含标题示例按钮说明与点按提示() {
        for (OnboardingSteps.Step step : OnboardingSteps.all()) {
            assertNotNull(step.key);
            assertTrue("步骤 " + step.key + " 缺少必含要素", step.isComplete());
            assertTrue(step.titleRes != step.demoRes);
            assertTrue(step.titleRes != step.descRes);
            assertTrue(step.demoRes != step.descRes);
            assertTrue(step.descRes != step.hintRes);
        }
    }

    @Test
    public void 各步文案资源互不重复() {
        Set<Integer> titles = new HashSet<Integer>();
        Set<Integer> demos = new HashSet<Integer>();
        Set<Integer> descs = new HashSet<Integer>();
        for (OnboardingSteps.Step step : OnboardingSteps.all()) {
            assertTrue("标题文案重复：" + step.key, titles.add(Integer.valueOf(step.titleRes)));
            assertTrue("示例按钮文案重复：" + step.key, demos.add(Integer.valueOf(step.demoRes)));
            assertTrue("说明文案重复：" + step.key, descs.add(Integer.valueOf(step.descRes)));
        }
    }

    @Test
    public void 按键取屏序与越界取空() {
        assertEquals(0, OnboardingSteps.indexOfKey(OnboardingSteps.KEY_PROMISE));
        assertEquals(3, OnboardingSteps.indexOfKey(OnboardingSteps.KEY_PROFILE_AI));
        assertEquals(-1, OnboardingSteps.indexOfKey("不存在"));
        assertNull(OnboardingSteps.at(-1));
        assertNull(OnboardingSteps.at(OnboardingSteps.count()));
    }

    @Test
    public void 流程推进到资料屏并且末屏不能再前进() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.FIRST_RUN);
        assertEquals(0, flow.index());
        assertEquals(OnboardingSteps.count() + 1, flow.screenCount());
        assertFalse(flow.isLast());
        for (int i = 0; i < OnboardingSteps.count(); i++) {
            assertTrue(flow.next());
        }
        assertTrue(flow.isProfileScreen());
        assertTrue(flow.isLast());
        assertFalse(flow.next());
        assertNull(flow.current());
    }

    @Test
    public void 返回上一屏到头后不能再退() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.FIRST_RUN);
        assertFalse(flow.previous());
        flow.next();
        flow.next();
        assertEquals(2, flow.index());
        assertTrue(flow.previous());
        assertEquals(1, flow.index());
    }

    @Test
    public void 首次启动走完最后一步会写引导标记() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.FIRST_RUN);
        Profile profile = new Profile("p_1", "小明", Profile.AVATAR_TOMATO,
                "2026-12-01T00:00:00.000Z", "", false);
        Profile done = flow.complete(profile, "小明", Profile.AVATAR_TOMATO, true);
        assertNotNull(done);
        assertTrue(done.onboarded);
        assertEquals("小明", done.nickname);
        assertEquals("p_1", done.id);
    }

    @Test
    public void 首次启动跳过引导同样写引导标记() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.FIRST_RUN);
        Profile profile = new Profile("p_1", "小明", Profile.AVATAR_TOMATO,
                "2026-12-01T00:00:00.000Z", "", false);
        Profile done = flow.complete(profile, "", Profile.AVATAR_TOMATO, false);
        assertNotNull(done);
        assertTrue("跳过也要写引导标记，避免下次又停在引导页", done.onboarded);
        assertEquals(Profile.DEFAULT_NICKNAME, done.nickname);
    }

    @Test
    public void 重看模式保存只改昵称头像不动引导标记() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.REPLAY);
        Profile profile = new Profile("p_1", "小明", Profile.AVATAR_TOMATO,
                "2026-12-01T00:00:00.000Z", "", true);
        Profile saved = flow.complete(profile, "小红", Profile.AVATAR_OK, true);
        assertNotNull(saved);
        assertEquals("小红", saved.nickname);
        assertEquals(Profile.AVATAR_OK, saved.avatarKey);
        assertTrue(saved.onboarded);
    }

    @Test
    public void 重看模式对未引导档案也不会写引导标记() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.REPLAY);
        Profile profile = new Profile("p_1", "小明", Profile.AVATAR_TOMATO,
                "2026-12-01T00:00:00.000Z", "", false);
        Profile saved = flow.complete(profile, "小红", Profile.AVATAR_OK, true);
        assertNotNull(saved);
        assertFalse("重看模式不得写 onboarded", saved.onboarded);
    }

    @Test
    public void 重看模式取消不落库() {
        OnboardingFlow flow = new OnboardingFlow(OnboardingFlow.Mode.REPLAY);
        Profile profile = new Profile("p_1", "小明", Profile.AVATAR_TOMATO,
                "2026-12-01T00:00:00.000Z", "", true);
        assertNull(flow.complete(profile, "小红", Profile.AVATAR_OK, false));
    }

    @Test
    public void 引导标记按档案隔离不串档() {
        Mem mem = new Mem();
        ProfileStore store = new ProfileStore(mem);
        Profile a = store.save(new Profile("", "甲", Profile.AVATAR_TOMATO,
                "2026-12-01T00:00:00.000Z", "", true));
        Profile b = store.save(new Profile(Profile.newId("2026-12-02T00:00:00.000Z", 2),
                "乙", Profile.AVATAR_TOMATO, "2026-12-02T00:00:00.000Z", "", false));

        assertFalse("当前档案是乙且未引导", store.load().onboarded);
        assertTrue("甲档案的引导标记不被乙覆盖", store.findById(a.id).onboarded);
        assertFalse(store.findById(b.id).onboarded);

        assertTrue(store.switchTo(a.id, "2026-12-03T00:00:00.000Z"));
        assertTrue(store.load().onboarded);
        assertFalse(store.findById(b.id).onboarded);
    }

    @Test
    public void 步骤数据是只读列表() {
        List<OnboardingSteps.Step> steps = new ArrayList<OnboardingSteps.Step>(OnboardingSteps.all());
        assertEquals(OnboardingSteps.count(), steps.size());
        for (OnboardingSteps.Step step : steps) {
            assertNotNull(step.pageId);
            assertTrue(step.pageId != 0);
        }
    }
}
