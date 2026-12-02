# [LOCKED] PLAN-2 — 移动端阶段：Android 客户端 + 服务端 token 鉴权

> 状态：LOCKED（父会话批准锁定，2026-12-02）
> 上游规范：`docs/SPEC.md`（用户拥有；本计划仅**追加** §12，其余一字不动）
> 关键架构决策（不可推翻）：**规则留在服务端，安卓只做 UI + API 调用**，不得重新实现 R1~R15

---

## 0. 需求复述

把已上线运行的 Web 版番茄工作法应用做成**安卓客户端**。安卓端实现四视图（今日 / 清单 / 回顾 / 设置），与 Web 版一一对应；领域规则全部留在服务端，安卓只调用 `/api/*`、解析 JSON、渲染界面。

技术栈：**Java + XML 视图**（不用 Kotlin、不用 Compose、不用 DataBinding）；零新增第三方依赖；HTTP 用 `java.net.HttpURLConnection`；JSON 用**自研纯 Java 解析器**（见 §7 偏离登记）。

附带一处**已获父会话显式授权**的服务端改动：`/api/*` 的 token 鉴权（属对外 API 契约变更，登记于 §7）。

---

## 1. 文件清单

### 1.1 服务端与 Web（4 个文件）

| # | 路径 | 核心改动点 |
|---|---|---|
| S1 | `server/config.js` | **改**：新增 `token: process.env.PP_TOKEN || ''` |
| S2 | `server/index.js` | **改**：`createServer()` 内对 `/api/*` 加鉴权闸门；`PP_TOKEN` 非空时校验 `Authorization: Bearer <token>`，不匹配 → `401 {ok:false,error:'未授权'}`；静态资源不鉴权。闸门置于 `readBody`/路由分发**之前** |
| S3 | `server/__tests__/auth.test.js` | **新增**：`node:test`。无头 401 / 错 token 401 / 正确 Bearer 200 / 静态资源 `/` 不鉴权 |
| S4 | `README.md` | **改**：配置项表加 `PP_TOKEN`；新增「局域网 + 手机访问」小节（`PP_HOST=0.0.0.0 PP_TOKEN=... node server/index.js`） |

### 1.2 Web 前端补 token（父会话裁决：必须做）

| # | 路径 | 核心改动点 |
|---|---|---|
| W1 | `public/js/api.js` | **改**：从 `localStorage['pp_token']` 读 token，非空时给每个 `/api/*` 请求加 `Authorization: Bearer <token>`；**默认空 → 请求头与现在完全一致，行为不变** |
| W2 | `public/js/views/settings.js` | **改**：设置页新增「访问令牌」输入框，保存到 `localStorage['pp_token']`（与安卓端键名统一） |

### 1.3 安卓工程（新建 `android/`）

**根构建文件（照抄 ExpressDelivery，零改动复制）**

| 路径 | 核心改动点 |
|---|---|
| `android/settings.gradle` | 阿里云三镜像 + google() + mavenCentral()，顺序同 ExpressDelivery；`rootProject.name = "PomodoroPromise"`；`include ':app'` |
| `android/build.gradle` | `alias(libs.plugins.android.application) apply false` |
| `android/gradle.properties` | `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8`、`org.gradle.configuration-cache=true`、`org.gradle.java.installations.paths=D\:/Users/summer/Downloads/Android/AndroidStudio/jbr`、`org.gradle.java.installations.auto-download=false`（**保险丝，不可删**） |
| `android/gradle/libs.versions.toml` | agp 9.3.0；appcompat 1.6.1 / material 1.10.0 / constraintlayout 2.1.4 / recyclerview 1.1.0 / cardview 1.0.0 / activity-ktx 1.8.0 / junit 4.13.2 —— 全部取自既有工程且缓存命中 |
| `android/gradle/wrapper/gradle-wrapper.{jar,properties}` | 从 ExpressDelivery 复制（Gradle 9.8.0） |
| `android/gradle/gradle-daemon-jvm.properties` | 从 ExpressDelivery 复制（`toolchainVersion=25`，配 jbr 本地工具链） |
| `android/gradlew`、`android/gradlew.bat` | 从 ExpressDelivery 复制 |
| `android/local.properties` | `sdk.dir=D\:\\Users\\summer\\Downloads\\Android\\Sdk`（**不入库**） |
| `android/.gitignore` | `.gradle/`、`build/`、`local.properties`、`*.apk` |

**app 模块**

| 路径 | 核心改动点 |
|---|---|
| `android/app/build.gradle` | namespace/applicationId = `com.xy.promisepromise`；`compileSdk { version = release(37) }`；minSdk 30 / targetSdk 37；Java 11；deps = appcompat/material/constraintlayout/recyclerview/cardview/activity-ktx + `testImplementation libs.junit` |
| `android/app/src/main/AndroidManifest.xml` | `INTERNET` 权限；`android:networkSecurityConfig="@xml/network_security_config"`；MainActivity LAUNCHER |
| `android/app/src/main/res/xml/network_security_config.xml` | `cleartextTrafficPermitted="true"`（放行局域网明文 HTTP） |
| `.../java/com/xy/promisepromise/json/Json.java` | **纯 Java JSON 解析器**（零依赖、JVM 可测）→ Map/List/String/Double/Boolean/null |
| `.../model/`（13 个类） | `AppState / Settings / ActivityItem / Today / CommittedEntry / Slot / SlotKind / Mark / UnplannedItem / TimerState / RecordRow / Stats / DrumBufferRope` —— **纯 Java，不 import android.***，含 `fromJson` 解析工厂 |
| `.../net/ApiClient.java` | `HttpURLConnection` + Authorization 头 + JSON 编解码 + 错误映射；**绝不在主线程做网络请求** |
| `.../net/ApiException.java` | 携带 HTTP 状态与服务端 `error` 文案 |
| `.../ui/AppController.java` | 应用级状态仓库（最后一次完整 state）+ `ExecutorService` 子线程 + 主线程回传 + **仅 running 时 1s 轮询** `/api/timer/state` + 响铃本地提示与 `ack` |
| `.../ui/Prefs.java` | SharedPreferences 存**服务器地址 / 访问令牌**（令牌键名 `pp_token`，与 Web 端统一） |
| `.../ui/TimerRingView.java` | 自绘 View：Canvas 画弧（进度环）+ 居中 `MM:SS` 倒数 |
| `.../ui/SlotsView.java` | 自绘 View：按 `slots` 顺序画 □ / ○ / △；`filled=true` → 形状内红色 X |
| `.../ui/TodayFragment.java` | 今日视图（见 §2.1） |
| `.../ui/ListFragment.java` | 清单视图（见 §2.2） |
| `.../ui/ReviewFragment.java` | 回顾视图（见 §2.3） |
| `.../ui/SettingsFragment.java` | 设置视图（见 §2.4） |
| `.../MainActivity.java` | 单 Activity + BottomNavigationView 四 Tab，持有 AppController |
| `.../res/layout/`（11 个） | `activity_main`、`fragment_{today,list,review,settings}`、`item_{today_entry,activity,record,urgent}`、`dialog_{mark,activity}` |
| `.../res/values/` | `colors`（番茄红 `#E4572E` + 米白纸感 + 深灰字）、`strings`、`themes`、`dimens` |
| `.../res/drawable/`、`menu/`、`mipmap-anydpi-v26/` | 形状 drawable、底部导航菜单、矢量 launcher（免 PNG） |

**单元测试（`app/src/test/java/com/xy/promisepromise/`）**

| 路径 | 覆盖点 |
|---|---|
| `JsonTest.java` | 解析器本身：转义（`\"` `\\` `\n` `\uXXXX`）、数字（整数/小数/负数/科学计数）、布尔、null、嵌套对象与数组、空数组与空对象；**类型区分**：`estimate` 整数、`pomodorosByMinutes` 的 key 是字符串数字 `"25"`、`slots[].filled` 是布尔 |
| `StateParserTest.java` | **state 解析**：settings / activityList / today.committed / timer / records / stats 字段映射 |
| `SlotSymbolTest.java` | **符号映射**：box→`□`、circle→`○`、triangle→`△`；`filled` → 形状内 X |
| `SlotOrderTest.java` | **slots 顺序**：box→circle→triangle 顺序保真、`filled` 判定正确 |

### 1.4 文档与仓库

| 路径 | 核心改动点 |
|---|---|
| `docs/SPEC.md` | **仅追加 §12**（其余一字不动），节末注记「移动端阶段契约，2026-12-02 由 Mavis 授权追加」 |
| `docs/PLAN/PLAN-2.md` | 本文件 |
| `.gitignore`（根） | 追加 `android/.gradle/`、`android/build/`、`android/app/build/`、`android/local.properties`、`*.apk` |

---

## 2. 视图实现要点（与 Web 版一一对应）

**2.1 今日**：圆环进度计时器（自绘 Canvas 弧）+ 居中倒数 `MM:SS`；当前活动 / 今日番茄数 / 未完成预估（= `committed` 中 `kind=box` 的 slot 总数，与 Web `totalReserved` 同口径）；开始 / 暂停 / 放弃(`reason:"void"`)；今日待办每行 = 标题 + 中断标记（`'` / `-`，每个 mark 一个字形）+ `SlotsView` 预估格 + 完成时**整行划掉** + 设为当前活动（●/○）；计划外紧急区；内部/外部中断按钮 → 弹窗输入标题 → `POST /api/today/mark`（`type` internal/external，`place` today/list）。

**2.2 清单**：表格行 = 勾选框 + 标题 + 预估番茄数 + 最后期限 + `U` 前缀；新增 / 编辑 / 删除；勾选后「提交为今日承诺」→ `POST /api/today/commit`；提示文案**以 `public/js/views/list.js` 实际原文为准**。

**2.3 回顾**：记录表四列（日期 / 番茄钟数 / 预估误差 / 重估次数）读 `GET /api/records`；统计三项读 `stats`；鼓·缓冲区·绳子读 `stats.drumBufferRope`（`drum/buffer/target/bufferDays/status/todayPomodoros`，status 三态中文映射）；四阶段按钮依次 `tracked → recorded → processed → visualized` → `POST /api/review {date, stage}`。

**2.4 设置**：服务器地址（默认 `http://192.168.1.100:3017`，提示不能用 localhost）、访问令牌（`pp_token`）→ SharedPreferences；番茄钟/短休息/长休息/长休息间隔/缓冲区天数 + 音效开关 → `PUT /api/settings`。

---

## 3. 执行顺序与 blocking edges

```
S1 服务端 token 实现 ──→ S2 鉴权测试 ──→ S4 README
W1 Web api.js 补 token ──→ W2 Web 设置页令牌框
A3 安卓根构建文件 ──→ A4 app 最小可编译骨架 ──→ 【首次 assembleDebug 冒烟】
B5 纯 Java Json ──→ B6 model 解析层 ──→ B7 JVM 单测
C8 ApiClient ─────┬──→ C9 AppController/Prefs
                  │
D10 今日视图 ──┐
D11 清单/回顾 ─┼──→ E13 SPEC §12 + README + .gitignore
D12 设置视图 ──┘
                                        │
F14 构建验收 ──→ F15 模拟器验证 ──→ F16 git 提交 ──→ F17 REVIEW
```

阻塞边：`B5→B6`、`B6→B7`、`B6+C8→C9`、`C9→D10~D12`、`D*~→E13`、`E13→F14`。

---

## 4. 影响范围

- **不触碰** `server/domain/rules.js`、`stats.js`、`timer.js` 及 `api/*` 的业务逻辑（仅 `index.js` 加一道闸门）。
- Web 前端 `public/js/api.js` + `public/js/views/settings.js` 的改动**仅在 token 非空时生效**，token 为空时请求头与现在完全一致 → 不破坏现有页面任何行为。
- 安卓端**零新增第三方依赖**：`{appcompat, material, constraintlayout, recyclerview, cardview, activity-ktx, junit(test)}` ⊆ 既有工程依赖集合；无 OkHttp/Retrofit/Gson/Room/Glide/Compose。
- 不修改 ExpressDelivery / LifeHelper 任何文件（只读取复制构建文件）。

---

## 5. 风险与回滚

| # | 风险 | 应对 | 回滚 |
|---|---|---|---|
| R1 | `org.json` 在 JVM 单测不可用（已实测为 Stub） | 自研纯 Java JSON 解析器（生产代码与单测共用同一实现） | 父会话已裁决：接受自研解析器，否决 `returnDefaultValues` 退路 |
| R2 | 离线构建缺依赖 | 依赖集合严格 ⊆ 既有工程且缓存命中；`--offline` 快速失败定位 | 回退到 ExpressDelivery 相同依赖集 |
| R3 | foojay 自动下载拖死构建 | `auto-download=false` + `installations.paths` + daemon `toolchainVersion=25` | 已在计划内 |
| R4 | 明文 HTTP 被 Android 9+ 拦截 | `network_security_config.xml` 放行 | 改回 `usesCleartextTraffic` |
| R5 | 无 AVD / SDK 无 cmdline-tools / 虚拟化不可用 | 手工写 AVD 配置文件尝试创建并启动 | 失败则**如实报告未验证 + 具体原因**，不伪造截图 |
| R6 | `PP_TOKEN` 启用后 Web 端 401 | W1+W2 补 token（父会话裁决：必须做） | `PP_TOKEN` 留空 → 行为完全不变 |
| R7 | 服务端 32 个既有单测被破坏 | 闸门仅在 `config.token` 非空时生效；既有测试不设 `PP_TOKEN` | 闸门可一键摘除 |

---

## 6. Definition of Done

| 验收项 | 可观察证据 |
|---|---|
| 1 | `android\gradlew.bat assembleDebug` 退出码 0，产出 `android/app/build/outputs/apk/debug/app-debug.apk` |
| 2 | `aapt dump badging app-debug.apk` 含 `package: name='com.xy.promisepromise'`、`sdkVersion:'30'`、`targetSdkVersion:'37'` |
| 3 | 依赖集合 ⊆ 既有工程；无 OkHttp/Retrofit/Gson/Room/Glide/Compose |
| 4 | `./gradlew test` 用例全绿，覆盖 state 解析 / slots 顺序 / filled 判定 / 符号映射 / JSON 转义与类型 |
| 5 | 鉴权实测：无头 401 / 错 token 401 / 正确 Bearer 200 / 静态资源不鉴权 |
| 6 | `npm test` 原有 32 例 + 新增鉴权用例全绿、0 failed |
| 7 | 四个视图布局与交互代码齐备 |
| 8 | 模拟器可启动 → 装 APK → 四视图截图；不可行 → 明确报告未验证 + 原因 |
| 9 | Web 端 `PP_TOKEN` 启用后可用性有实测证据 |

---

## 7. 契约扩展登记

1. **新增环境变量 `PP_TOKEN`**：非空时 `/api/*` 需 `Authorization: Bearer <token>`，否则 `401 {ok:false,error:"未授权"}`；`PP_TOKEN` 为空时**行为完全不变**；静态资源（`/`、`/styles.css`、`/js/*`）不鉴权。**属对外 API 契约变更，已获父会话显式授权。**
2. **`POST /api/review` 实际契约为 `{date, stage}`**（SPEC §8 只列 `{date}`）→ §12 如实记录该出入，安卓按实现发送。
3. **依赖约定**：Android 端零第三方依赖；JSON 解析用自研纯 Java 解析器而非 `org.json`（**已批准的偏离**，理由：`android.jar` 的 `org.json` 为 Stub，JVM 单测不可用，而 DoD#4 要求真实 JSON 解析被单测覆盖）。
4. **令牌键名统一**：Web 端 `localStorage['pp_token']` ↔ 安卓端 SharedPreferences `pp_token`，README 写清。
5. **SPEC §2 与 §12 的关系**：§12 显式声明本期移动端阶段**豁免** §2「原生 Android 代码」排除项，其余 §2 排除项继续有效。

---

## 8. 执行步骤（17 步）

| 步 | 内容 |
|---|---|
| 1 | `server/config.js` + `server/index.js` 实现 token 鉴权 |
| 2 | `server/__tests__/auth.test.js` + 跑 `npm test` |
| 3 | Web 前端补 token（`api.js` + `views/settings.js`） |
| 4 | 安卓根构建文件（settings/build/gradle.properties/toml/wrapper/local.properties/.gitignore） |
| 5 | app 最小骨架（build.gradle/manifest/基础 res）+ 首次 `assembleDebug` 冒烟 |
| 6 | 纯 Java `Json` 解析器 |
| 7 | `model/` 解析层（13 个类） |
| 8 | JVM 单测（Json/StateParser/SlotSymbol/SlotOrder） |
| 9 | `net/ApiClient` + `ApiException` |
| 10 | `ui/AppController` + `ui/Prefs` |
| 11 | 今日视图（TimerRingView / SlotsView / TodayFragment + 布局） |
| 12 | 清单视图 + 回顾视图 |
| 13 | 设置视图 + MainActivity + 底部导航 |
| 14 | SPEC §12 + README + 根 .gitignore |
| 15 | 构建验收：`assembleDebug` + `aapt dump badging` + `./gradlew test` |
| 16 | 模拟器验证（创建 AVD → 装 APK → 四视图截图；失败则如实报告） |
| 17 | git 分支提交 + REVIEW 清单 + 逐条 DoD 证据 |
