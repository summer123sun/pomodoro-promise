# PLAN-21 设备内多用户档案 + 数据隔离（Android）

日期：2026-12-29
需求（用户已确认的方向）：设备内多档案切换，每人一份完全独立的数据与同步账本。

## 0. 边界
- 只改 Android 端；不改 Windows 端；不动 `fixtures/golden/` 契约与既有单测断言；不新增第三方依赖；不改业务规则（`engine/Rules.java`）。
- 不新增 color token（复用既有 `R.color.*`）；不改动上一轮 UI 改造成果；保留所有既有 view id 与入口；不 commit / push。
- 设备级同步设置（同步设备名 / 端口，`pomodoro_promise` 文件）保持全局，不进档案分区。
- 行尾：所改文件均为 CRLF，新增文件与新增内容沿用 CRLF。

## 1. 设计：档案分区键规则
业务状态与同步账本都按档案 id 分区存放于本机状态文件（`pomodoro_promise_local`）：

| 用途 | 分区键规则 | 示例 |
|---|---|---|
| 业务状态（清单 / 计时 / 回顾 / 设置） | `state_<profileId>` | `state_p_2026_12_28T16_30_37_140Z_1` |
| 扩展元数据（对等账本 / 上次同步时间） | `meta_<profileId>_<metaKey>` | `meta_p_2026_12_28T16_30_37_140Z_1_peer_ledger` |
| 旧版未分区键（仅迁移期存在） | `state_json` / `<metaKey>` | 迁移完成后清理 |

- 档案 id：`p_<时间戳>_<序号>`，仅含字母数字与下划线（`Profile.sanitizeId`），保证派生键名干净可控。
- 档案索引：账号文件（`pomodoro_promise_account`，键 `profile_json`）内的 `profiles` 数组 + `currentProfileId` + `profilesMigrated`；
  顶层旧字段保留当前档案镜像，老版本读取路径不受影响；账号文件仍只有一个键。
- 分区作用域由 `LocalStore.setScope(profileId)` 承担；未建立档案时（scope 为空）沿用旧键，既有单测语义不变。

## 2. 设计：旧数据迁移策略（不丢老用户数据）
`local/ProfileMigration.migrate(ProfileStore, LocalStore, nowIso)`：
1. 旧账号（昵称 / 头像 / 创建时间 / 引导标记）收进档案索引，作为默认档案落点（`ProfileStore.ensureDefaultProfile`）；
2. 档案索引无迁移标记时，把旧键空间的 `state_json` 与**全部既有 meta 键**归入默认档案分区（只补齐缺失键，不覆盖分区已有数据），
   复制完成后删除旧键（`LocalStore.adoptLegacyInto`）；
3. 置迁移标记（`profilesMigrated`）→ 幂等，重复启动不重复迁移、不重复建档案；
4. 迁移标记已置位后仍清理残留旧键（`discardLegacyKeys`），避免旧键与分区状态形成两个数据源；
5. 设备上既无旧账号也无旧数据时**不建立空档案**（返回空 scope，等首次引导落库档案后再迁移）。

## 3. 涉及文件
新增：
- `android/app/src/main/java/com/xy/promisepromise/local/ProfileMigration.java`
- `android/app/src/main/res/layout/item_profile_row.xml`
- `android/app/src/test/java/com/xy/promisepromise/local/ProfileIsolationTest.java`

修改：
- `account/Profile.java`：加 `id` / `lastUsedAt`（旧 4 参构造保留）。
- `account/ProfileStore.java`：档案索引（profiles / currentProfileId / profilesMigrated）、新建 / 切换 / 改名 / 查档案。
- `local/LocalStore.java`：分区作用域、分区键派生、键空间枚举（可选能力 `KeySpace`）、`adoptLegacyInto` / `discardLegacyKeys`、按档案清理。
- `local/LocalEngine.java`：`switchProfile(profileId)`（换分区并丢弃缓存账本）；`LocalEngine(Context)` 按当前档案建存储。
- `ui/AppController.java`：启动时执行迁移并绑定分区；档案 API（currentProfile / profiles / isTimerRunning / switchProfile / createProfile / updateProfile / syncScopeText）。
- `service/PomodoroService.java`：前台服务按当前档案分区读写计时（切换档案后自动重绑），不再写旧版未分区键空间。
- `ui/AccountFragment.java`：档案列表、切换、新建、改名改头像、运行中计时的切换拦截。
- `ui/SyncSettingsFragment.java` + `res/layout/fragment_sync_settings.xml`：同步范围显示当前档案。
- `res/layout/fragment_account.xml`：新增「本机档案」分组卡（保留既有 id）。
- `res/values/strings.xml`：档案相关文案 + 重置文案改为「只清当前档案」。

## 4. 验收结果
- `./gradlew.bat --offline :app:testDebugUnitTest assembleDebug`：BUILD SUCCESSFUL，75 例 0 失败（既有 68 + 新增 7）。
- `node tools/contrast-check.js`：退出码 0（0 未达标 / 0 不一致）。
- 模拟器 Pixel_6 实拍：`images/android/r26/r26_*.png`（9 张）。
- 老数据不丢：升级前 7 天历史（12-21~12-28）升级后仍在原档案。

## 5. 未验证与已知不足
- 运行中计时拦截切换：代码与控制器守卫已实现，模拟器端到端未完成复验（选「当前活动」需从「全部任务」进入，流程较深）。
- 对端合并：本机侧严格按档案分区；同一台电脑若先后同步两个档案，电脑端会把两者合并（Windows 端协议本轮不改）。
