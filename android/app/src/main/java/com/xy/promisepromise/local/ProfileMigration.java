package com.xy.promisepromise.local;

import com.xy.promisepromise.account.ProfileStore;

/**
 * 档案分区迁移：升级后首次运行时，把旧版键空间（state_json 与全部既有 meta 键）
 * 归入一个默认档案，昵称与头像沿用旧账号；此后业务状态、清单、记录与对等同步账本
 * 都按档案分区保存，两个档案互不可见、互不覆盖。
 *
 * 迁移幂等：档案索引里标记完成后不再重复迁移；设备上既没有旧账号也没有旧数据时
 * 不建立空档案（保持设备上零档案的干净状态，等首次引导时再落库）。
 */
public final class ProfileMigration {

    private ProfileMigration() {
    }

    /**
     * 执行迁移，返回当前档案 id（空串表示设备上还没有档案）。
     *
     * @param profiles 账号与档案索引
     * @param store    本机状态存储（旧键空间所在文件）
     * @param nowIso   当前时间（ISO），用于默认档案的创建时间
     */
    public static String migrate(ProfileStore profiles, LocalStore store, String nowIso) {
        if (profiles == null || store == null) return "";
        String defaultId = profiles.ensureDefaultProfile(nowIso);
        if (!profiles.profilesMigrated()) {
            String target = defaultId.isEmpty() ? profiles.currentProfileId() : defaultId;
            // 设备上还没有档案时保留旧键：等首次引导落库档案后再迁移，避免丢数据
            if (target.isEmpty()) return "";
            store.adoptLegacyInto(target);
            profiles.markMigrated();
        }
        // 迁移完成后旧键已无来源，统一清掉，避免与分区状态形成两个数据源
        store.discardLegacyKeys();
        return profiles.currentProfileId();
    }
}
