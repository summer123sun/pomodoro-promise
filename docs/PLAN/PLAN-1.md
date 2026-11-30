# [LOCKED] PLAN-1 — Pomodoro Promise 实现计划

> 状态：LOCKED（父会话批准锁定，2026-11-30）
> 上游规范：`docs/SPEC.md`（用户拥有，本计划不得反向修改）
> 参考材料（只读）：`D:\summer\maxmin\documents\番茄工作法图解-读书笔记.md`、`_extract/full_text.txt`、`_extract/images/`、原书 epub

---

## 0. 需求复述

把《番茄工作法图解》的番茄工作法做成**真正能跑起来**的应用：Web 优先，核心四件套（活动清单 / 今日待办 / 番茄计时器 / 每日回顾），Node 后端 + JSON 文件存储，**零第三方运行时依赖**。

后端是领域规则的唯一实现处（原子性、预估规则、计数口径、统计），前端只渲染与交互；番茄钟由后端计时；每次写操作返回完整新状态，前端整体重渲染。

---

## 1. 文件清单

### 1.1 后端（新建）

| # | 路径 | 核心改动点 |
|---|---|---|
| 1 | `package.json` | 仅 `scripts`（`start` / `test`），**无 `dependencies`**；`engines.node >= 20` |
| 2 | `.gitignore` | `data/`、`node_modules/`、`tmp/`、`*.tmp` |
| 3 | `server/config.js` | 配置项：`host`（默认 `127.0.0.1`，`PP_HOST` 覆盖）、`port`（默认 `3017`，`PP_PORT` 覆盖）、`dataFile`（`PP_DATA_FILE` 覆盖）、`publicDir`、`indexFile`。监听地址与端口**均为配置项**，业务代码不得硬编码 |
| 4 | `server/store.js` | 内存缓存 + 读盘 + **原子写**（写 `state.json.tmp` → `fs.renameSync` 覆盖）+ `save/load/clearCache` |
| 5 | `server/domain/rules.js` | 领域规则纯函数：初始状态、预估校验（R5）、slots 构建、画 X 与重估序列（R6）、中断标记（R7/R8/R9）、承诺与挑选（R10/R14）、完成/撤销、预估误差（R12）、惰性日切（G4） |
| 6 | `server/domain/stats.js` | 鼓-缓冲区-绳子（R13，按修正后口径）、日均番茄数、平均每活动番茄数、平均滞留天数 |
| 7 | `server/domain/timer.js` | 服务端计时状态机：`start/pause/resume/stop/ack/remainingSeconds`；**惰性结算**：任何读请求按 `endsAt` 自动判定走完并结算（含分桶计数与画 X） |
| 8 | `server/api/activities.js` | 活动 CRUD + 预估校验 + `>7` 拆分提示 |
| 9 | `server/api/today.js` | `commit/pick/mark/slot/finish/undo-finish`；focus 运行中拒绝切换活动（R2） |
| 10 | `server/api/timer.js` | `start/pause/resume/stop/state/ack` |
| 11 | `server/api/records.js` | `GET /api/records`、`POST /api/review`（R11 四阶段）、`GET /api/stats` |
| 12 | `server/api/settings.js` | `GET/PUT /api/settings`、`POST /api/import`（G5，UI 二次确认） |
| 13 | `server/index.js` | `node:http` 服务、路由表（带 `:id` 参数）、JSON body 解析、静态文件服务、400/404、启动打印地址；`require.main === module` 时启动，导出 `createServer` 供测试使用 |

### 1.2 测试（新建）

| # | 路径 | 核心改动点 |
|---|---|---|
| 14 | `server/__tests__/rules.test.js` | `node:test`：**R1 原子性**、**R6 重估序列**、**R12 预估误差符号** |
| 15 | `server/__tests__/stats.test.js` | **R13 鼓-缓冲区-绳子**（日均鼓、目标缓冲区、过剩、萧条） |
| 16 | `server/__tests__/api.test.js` | HTTP 契约 + 持久化（重启后数据在、无 `.tmp` 残留） |

### 1.3 前端（新建，全部传统 `<script>` 顺序加载、挂 `PP` 全局命名空间，**禁止 ES Modules**）

| # | 路径 | 核心改动点 |
|---|---|---|
| 17 | `index.html` | 四视图容器 + 底部 Tab；顺序加载 `public/js/*` |
| 18 | `public/styles.css` | 番茄红 `#E4572E` + 米白纸感 + 深灰字；桌面居中单列 ≤960px；**375px 起可用**（R15） |
| 19 | `public/js/util.js` | 逃逸、`MM:SS` 格式化、日期工具 |
| 20 | `public/js/api.js` | fetch 封装（统一错误处理，返回完整状态） |
| 21 | `public/js/state.js` | 前端状态仓库、**整体重渲染**调度、输入值保留 |
| 22 | `public/js/symbols.js` | □ / ○ / △ 轮廓 + 红色 Ｘ、撇号 `'`、减号 `-`、`U` 前缀、整行划掉 |
| 23 | `public/js/sound.js` | Web Audio 合成铃音（零音频文件） |
| 24 | `public/js/timer.js` | SVG 环形进度 + 倒数 `MM:SS` + 轮询对齐 + 响铃提醒 + 标题闪烁 |
| 25 | `public/js/views/today.js` | 今日视图：计时器、当前活动、中断标记、今日待办、计划外紧急、重估提示 |
| 26 | `public/js/views/list.js` | 清单视图：新增/编辑/删除、预估、期限、U 标记、勾选提交承诺 |
| 27 | `public/js/views/review.js` | 回顾视图：记录表四列、统计区、鼓-缓冲区-绳子仪表、四阶段回顾 |
| 28 | `public/js/views/settings.js` | 设置视图：时长、间隔、缓冲区天数、音效、导出/导入 |
| 29 | `public/js/app.js` | 引导：初始拉取、Tab 切换、事件委托、快捷键（空格/Esc） |

### 1.4 文档与运行时（新建）

| # | 路径 | 核心改动点 |
|---|---|---|
| 30 | `README.md` | 启动、配置项、测试命令、规则与原书出处对照 |
| 31 | `data/state.json` | **运行时生成**，不预置、不手工编辑 |
| 32 | `docs/PLAN/PLAN-1.md` | 本文件（LOCKED） |

---

## 2. 执行顺序与 blocking edges

```
① package.json + .gitignore + server/config.js
        │
② server/store.js  ←─ ①
        │
③ server/domain/rules.js ─┐
④ server/domain/stats.js ─┤  ③④⑤ 彼此无依赖
⑤ server/domain/timer.js  ─┘ ←─ ②
        │
⑥ server/api/{activities,today,timer,records,settings}.js ←─ ③④⑤
        │
⑦ server/index.js（路由 + 静态服务 + 惰性结算挂载）←─ ⑥
        │
⑧ server/__tests__/{rules,stats,api}.test.js ←─ ③④⑤⑥⑦
        │
⑨ index.html + public/styles.css
        │
⑩ public/js/{util,api,state,symbols,sound,timer}.js ←─ ⑦（依赖 API 契约）
        │
⑪ public/js/views/*.js + public/js/app.js ←─ ⑩
        │
⑫ README.md + 逐条核对 15 条 DoD + REVIEW 清单
        │
⑬ git init + 一次初始提交（不 push、不建远程）
```

blocking 边：`①→②→{③,④,⑤}→⑥→⑦→⑧`、`⑦→⑩→⑪`、`⑫→⑬`。

---

## 3. 影响范围

- **全新目录**，不触碰 `docs/SPEC.md`（仅 R13 一条按授权修正）、`_extract/`、epub。
- 不引入任何 npm 包；不部署、不对外公开、不 push。
- 后端为单机单进程假设（SPEC §2），不做并发写入合并。

---

## 4. 风险与回滚

| 风险 | 缓解 | 回滚 |
|---|---|---|
| Windows 下 `rename` 覆盖语义 | `api.test.js` 断言写后无 `.tmp` 残留、重启后数据完整 | 失败时抛 500 且保留旧文件 |
| 惰性日切误归档 | 仅 `today.date !== 本地今日` 时触发；单测覆盖 | 删除 `data/state.json` 回到初始态 |
| 惰性结算重复计数 | `settledAt` 幂等标记；单测覆盖 | — |
| 前端文件多、易漏渲染 | 每视图独立渲染函数；渲染前后做输入值保留 | 单文件删除即回退 |
| 轮询与后端计时漂移 | 前端以服务端 `endsAt` 为准，本地只做显示插值 | — |

回滚前提：工作区非 git 仓库（执行前 `git init` 于步骤 ⑬），产物均为新建文件，回滚 = 删除上表新增文件。

---

## 5. 缺口裁决（父会话 2026-11-30）

| # | 裁决 |
|---|---|
| G1 | 圆圈/三角形数量 = **二次预估的数目**；`reestimateCount` 可选字段 + UI 弹窗输入，**默认 1** |
| G2 | 回顾四阶段 = 跟踪 / 记录 / 处理 / 可视化；`records[].stages` 字段扩展批准；`visualized` 完成时 `reviewed=true` |
| G3 | 活动增补可选字段 `doneAt`（完成写入、撤销清除） |
| G4 | 惰性日切（归档昨日 → 重建今日） |
| G5 | `POST /api/import` 纳入本期，语义 = 覆盖当前状态，UI 二次确认；导出走前端 Blob |
| G6 | **鼓 = 近 7 日标准长度番茄钟日均值**；历史不足 7 天用现有天数平均；无历史退回当日值。目标缓冲区 = 鼓 × `bufferDays`。缓冲区 = 活动清单未完成活动预估总和。> 目标 → 过剩，< 目标 → 萧条。统计同时返回 `todayPomodoros`，判定只用日均鼓 |

G6 附带：**同步修正 `docs/SPEC.md` 的 R13 条目**（仅此一条），并注明「口径依原书第 5 章『鼓-缓冲区-绳子』，2026-11-30 由 Mavis 修正」。

---

## 6. Definition of Done（映射 SPEC §10）

| SPEC DoD | 达成手段 | 步骤 |
|---|---|---|
| 1 启动无报错 | `node server/index.js` 打印地址，页面无控制台错误 | ⑦⑨⑩⑫ |
| 2 建活动→勾选→提交→出方格 | `POST /api/activities` + `/api/today/commit` + `buildSlots` | ③⑥⑪ |
| 3 25 分钟钟走字→响铃画 X→计数 +1 | 服务端计时 + 惰性结算 | ⑤⑦⑪ |
| 4 放弃→计数不变、作废 +1 | `voidPomodoro` | ③⑥⑪ |
| 5 内部中断记撇号 + 落计划外紧急、钟继续 | `markInterruption`（不动 timer） | ③⑥⑪ |
| 6 外部中断记减号 + 落清单(U) | 同上 `type=external` | ③⑥⑪ |
| 7 方格满→圆圈→三角形 | `drawX` + 重估序列 | ③⑧⑪ |
| 8 拒小数、>7 拆分提示 | `validateEstimate` + UI 提示 | ③⑥⑪ |
| 9 记录四列 + 鼓/缓冲区/绳子 | `computeEstimateError` / `drumBufferRope` | ④⑥⑪ |
| 10 回顾走完 → `reviewed=true` | `POST /api/review` 四阶段留痕 | ⑥⑪ |
| 11 刷新/重开/重启数据保留 | store 持久化 + 惰性日切 | ②④⑧⑫ |
| 12 原子写 | tmp + rename + 断言 | ②⑧ |
| 13 375px 可用 | CSS 断点 | ⑨⑪⑫ |
| 14 单测覆盖 R1/R6/R12/R13 | `node --test` | ⑧ |
| 15 零第三方依赖 | `package.json` 无 `dependencies` | ①⑫ |

---

## 7. 契约扩展登记（透明留痕）

| 扩展 | 授权 | 说明 |
|---|---|---|
| `POST /api/today/slot` 增加可选 `reestimateCount` | G1 | 默认 1；用于「二次预估的数目」 |
| `records[].stages` | G2 | 跟踪/记录/处理/可视化 留痕 |
| `records[].slotsUsed` / `activitiesCompleted` | 统计需要 | 支撑「平均每活动番茄数」（§8 要求） |
| 活动 `doneAt` | G3 | 支撑「平均滞留天数」（§8 要求） |
| `POST /api/import` | G5 | 覆盖状态，UI 二次确认 |
| `GET /api/timer/state` 增加顶层 `remaining` | 实现需要 | 前端倒数插值；状态体不变 |
