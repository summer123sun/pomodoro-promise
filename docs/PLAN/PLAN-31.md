# PLAN-31 批次 4：构建瘦身 + 对比度门禁升级 + 删死代码 + 交付链路（2027-01-01）

> 轮次：2027-01-01（承接 PLAN-30；依据 docs/ASSESSMENT-2027-01-01.md 的 P1-7 / P1-8 / P1-9 / P1-10）
> 本轮只动 Android 端与仓库工具链；不改引擎语义、状态结构、对等同步协议、共享 golden 夹具与 Windows 端。

## 1. 问题

1. **P1-8 构建瘦身**：release 关着 R8 与资源压缩；3 个直接依赖 0 引用；4 个 MiSans 字重 6.8 MB 常驻；fragment 1.3.6 落后。
2. **P1-9 对比度门禁失效**：`normalizeHex` 砍掉 alpha（玻璃色按不透明纯白算）；只覆盖约一半 token，`glass_*` 全在门禁视野外；强制「浅色 == 夜色」却让人以为在跑深色检查。
3. **P1-7 死代码**：约 4,000 行 0 引用代码（GlassCalendarView / CardStackView / JellyButtonDrawable / RollingNumberView / OdometerTextView / DailyNoteStore）。
4. **P1-10 交付链路脱节**：缺 keystore 时 `assembleRelease` 静默产出未签名包；CI 无 release job / 无签名 / 无体积门槛；磁盘上的 release 包是 2026-12-24 的旧产物。

## 2. 改法

- **release 瘦身**：开 `optimization.enable` + `minifyEnabled` + `shrinkResources`；排掉 material 传递依赖里的 recyclerview / viewpager2。**cardview / constraintlayout 不能排**（material 自己的资源在 AAPT2 链接期就要它们的 attr）。
- **签名**：环境变量优先 → local.properties 兜底；两处都没有就在 `packageRelease` 前明确失败并报中文原因。
- **对比度脚本**：alpha 保留并合成到真实背板（paper）；覆盖扩到 `glass_*`；深色口径如实标注；两端对齐检查按 AARRGGBB 比。
- **删死代码**：6 个类 + 1 个孤儿测试，删前逐个取证（类名 / 构造 / 继承 / res 自定义视图全名 / 字符串 / 反射 / 测试）。`NoticeHolder` 按 SPEC 保留。
- **CI**：新增 release job（Secrets 签名 + 体积门槛 + 上传产物），修正注释里的过时测试数。

## 3. 边界与不变量

- 不新增 Gradle 依赖；不改引擎 / 状态结构 / 同步协议 / 夹具 / Windows 端。
- 体积门槛取实测值 ×1.10 = 8,000,000 字节，既留余量又能挡住「误关 R8」这类包体翻倍的回归。
- R8 必须**实机验证**：临时 `applicationIdSuffix` 与 debug 包并存安装、实跑 7 页、验完移除后缀并卸载。

## 4. 验收

- Android：27 类 / **174 例** 0 失败；release APK **7,257,853 字节**。
- Windows：**67 例**通过（本轮未动 Windows）。
- `node tools/contrast-check.js`：55 行配对 / 31 token，未达标 0、token 不一致 0、退出码 0。
- 缺凭证路径实测：BUILD FAILED + 中文原因，local.properties 原样还原。
- R8 实机：7 页实拍渲染正常，FATAL 全 0。

## 5. 遗留

- 字体子集化（MiSans 6.8 MB 占 APK 65%，预计能再省约 4.7 MB）——本轮 7 个字重全部有活引用，删无可删。
- `glass_line` / `glass_highlight` 两个 0 引用颜色 token 未删。
- `fragment` 仍钉 1.3.6；升级会牵动生命周期行为，单独一轮。
- `/api/peer/ping` 仍免鉴权（承批次 2a）。
