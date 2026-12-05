# 交付说明 —— 同步机制与移动端打磨阶段（Run A）

> 对应计划：`docs/PLAN/PLAN-4.md`（[LOCKED]）
> 规范：`docs/SPEC.md` §14
> 日期：2026-12-06

---

## 1. 已签名安装包

| 项 | 值 |
|---|---|
| 文件名 | `PomodoroPromise-1.1.0-release.apk` |
| 归档路径 | `D:\summer\maxmin\tmp\PomodoroPromise-1.1.0-release.apk`（**不打包 zip**） |
| 构建产物 | `android/app/build/outputs/apk/release/app-release.apk` |
| 大小 | 10,097,226 字节（约 9.6 MB） |
| SHA256 | `C1161C78C35BADC3812DC5D8FF50BBBE8CD53C40CD235BD306C2E45136DA625E` |
| package | `com.xy.promisepromise` |
| versionName / versionCode | `1.1.0` / `2` |
| minSdk / targetSdk / compileSdk | 30 / 37 / 37 |
| 签名 | v1 + v2 + v3（`apksigner verify` 通过） |
| 证书 SHA-256 | `e8f551ca7b98e3a7922c0399937629b4788d8d5cf8ae8246623b577d5da25826` |

安装与验证：

```powershell
& 'D:\Users\summer\Downloads\Android\Sdk\platform-tools\adb.exe' install -r 'D:\summer\maxmin\tmp\PomodoroPromise-1.1.0-release.apk'
& 'D:\Users\summer\Downloads\Android\Sdk\platform-tools\adb.exe' shell am start -n com.xy.promisepromise/.MainActivity
```

---

## 2. 签名密钥库（课程项目固定口令）

| 项 | 值 |
|---|---|
| 路径 | `android/keystore/pp-release.jks`（**不入库**，`.gitignore` 已加 `android/keystore/`） |
| 别名 | `pp-release` |
| 库口令 / 密钥口令 | `pompromise2026` / `pompromise2026` |
| 算法 | RSA 2048，SHA384withRSA，有效期 10,000 天 |
| 主体 | `CN=Pomodoro Promise, OU=Mobile Development Course Project, O=Pomodoro Promise, L=Beijing, ST=Beijing, C=CN` |

凭证同时写在 `android/local.properties`（该文件已在 `.gitignore` 内）：

```properties
PP_STORE_FILE=D:/summer/Pomodoro Promise/android/keystore/pp-release.jks
PP_STORE_PASSWORD=pompromise2026
PP_KEY_ALIAS=pp-release
PP_KEY_PASSWORD=pompromise2026
```

### 自行重新生成

```powershell
& 'D:\Users\summer\Downloads\Android\AndroidStudio\jbr\bin\keytool.exe' -genkeypair -v -keystore 'android\keystore\pp-release.jks' -alias 'pp-release' -keyalg RSA -keysize 2048 -validity 10000 -storepass '<新口令>' -keypass '<新口令>' -dname 'CN=Pomodoro Promise, OU=Mobile Development Course Project, O=Pomodoro Promise, L=Beijing, ST=Beijing, C=CN'
# 然后同步修改 android/local.properties 里的四个 PP_* 键，再重新 assembleRelease
```

> 注意：**换了密钥库就不能覆盖安装旧包**（签名不一致），需先卸载旧包
> （`adb uninstall com.xy.promisepromise`）或提升 versionCode。

---

## 3. 本批新增能力速览

### 3.1 同步（SPEC §14）

| 端 | 能力 |
|---|---|
| 服务端 | `GET /api/sync/state`、`GET /api/sync/changes?since=`、`POST /api/sync/push`；全局 rev + 变更日志（最近 500 条）+ 冲突记录；**既有写操作也会记录变更** |
| 安卓端 | 本地缓存（SharedPreferences，存完整 state JSON）+ 待推送队列 + 离线标记 + 指数退避重试；**前台可见时 8 秒增量拉取 + onResume 必拉**；今日页顶栏显示「已同步 rev=N ｜ 待推送 M 条 ｜ 上次同步时间」 |
| Windows 端 | 设置页「同步」卡片（地址 / 令牌 / 立即同步 / 自动同步开关 / 间隔默认 10 秒）；**定时 + 启动 + 获得焦点**三处主动拉取；冲突提示「部分本地改动被服务端较新版本覆盖」；未配置地址时**完全离线**，行为与原来一致 |

冲突裁决：**字段级 last-write-wins，以服务端时间戳为准**。服务端与桌面端各有一套实现，
用 `windows/tools/parity/` 的双实现逐字节比对工具钉死（既有 46 + 新增 16 = **62 个用例全绿**）。

### 3.2 后台可靠响铃（SPEC §14.12）

- 前台服务 `com.xy.promisepromise.service.PomodoroService`（`foregroundServiceType="specialUse"`，
  子类型已在 manifest 声明「番茄钟计时提醒」）。
- 常驻通知按秒显示**剩余时间**（时间基准是服务端 `endsAt`，服务不自建计时）。
- 到点发高优先级通知 + 播**系统默认通知音**（不引入外部音频文件）。
- 响铃与 `POST /api/timer/ack` 由 `AppController.notifyRung(settledAt, kind)` 统一去重，
  **ack 只发生一次**，随后自动衔接短/长休息。
- 应用被杀后重启会从服务端恢复计时状态并重新拉起前台服务。

### 3.3 「关于」页

设置页 →「关于本应用」：版本、versionCode、构建时间、包名、规则来源（《番茄工作法图解》/ Staffan Nöteberg）、
同步机制说明、许可证。

---

## 4. 复现验证命令

```powershell
# 服务端单测（67 个）
node --test 'server/__tests__/*.test.js'

# 双实现逐字节比对（62 个用例）
powershell -NoProfile -ExecutionPolicy Bypass -File windows\tools\parity\parity.ps1

# 安卓单测
cd android; $env:GRADLE_USER_HOME='D:\Users\summer\Downloads\Android\.gradle'
.\gradlew.bat --offline :app:testDebugUnitTest

# 安卓正式包（离线构建）
.\gradlew.bat --offline :app:assembleRelease
```

---

## 5. 已知限制（诚实记录）

1. **离线可写范围被收窄**：安卓端**不得**在本地重实现 R1~R15（§12.1），因此离线时只允许提交
   「不含规则判定」的字段级改动（设置项标量、活动标题 / 预估、今日待办标题）；
   承诺 / 画 X / 中断标记 / 完成 / 计时 / 回顾等操作离线时**不可用**。
2. **时钟依赖**：LWW 用写入方的本地时钟，两端设备时钟偏差会直接影响裁决结果（本批未做时钟校准）。
3. **变更日志窗口 500 条**：客户端离线超过窗口后 `/api/sync/changes` 返回 `truncated`，客户端自动退回全量拉取。
4. **同分钟内的多次写入**：客户端连续改同一字段时，以最后一次为准（队列按 path 去重）。
5. 安卓端**未**接入 instrumented UI 测试（按任务书要求走零依赖 adb + uiautomator 脚本方案）。
