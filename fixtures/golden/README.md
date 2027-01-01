# 共享 golden 夹具（阶段0 冻结，阶段4 起作为静态契约）

本目录是「双端本地优先 + 对等局域网同步」架构下，Windows（C#/.NET）与 Android（Java）两端
共同遵守的一致性契约。旧服务端（`server/`）与 parity 工具（`windows/tools/parity/`）已在阶段4移除；
两端各自内置规则引擎，统一回放本目录的静态夹具，防止两端规则漂移。

## 文件

- `core-cases.json`：业务规则/统计/计时/本地接口用例（输入）。
  - 结构：`{ _comment, clock, states, cases }`；`steps` 按顺序执行，
    最后一个 `op` 的返回值为 `value`，执行后的完整状态为 `state`。
  - 来源：阶段0 从旧 parity 用例冻结全部不含 `sync.*` 步骤的用例，并补充未覆盖的非 sync op（共 68 例）。
    `stats.totalPomodoros` 在旧 JS parity 派发中无对应导出（历史死分支），故不在夹具覆盖范围；
    `sync.*` 属于旧的角色式同步，由 `merge-vectors.json` 取代。
  - `clock` 固定为 `2026-12-03T02:00:00.000Z`（UTC+8 本地 10:00，自然日仍为 2026-12-03）。
- `core-expected.json`：`core-cases.json` 逐例的期望输出数组（顺序一致），每项
  `{ id, ok, value?, error?, state }`，已做确定性归一化（见下）。
- `merge-vectors.json`：对称字段级 LWW 合并向量，每项 `{ id, a, b, expected }`；
  `a`/`b` 为信封或 `null`，`expected` 为对称合并结果信封。冻结时已断言交换律与幂等性。
- `snapshot-vectors.json`：快照级对称合并向量，每项 `{ id, local, remote, expected }`；
  `local`/`remote`/`expected` 为 `{ path: envelope }` 映射。冻结时同样断言交换律与幂等性。
- `core-cases-autoarrange.json`：批次2b 追加的业务用例（输入）。
  - 结构与 `core-cases.json` 相同；36 例 / 12 个状态，`clock` 固定为 `2026-12-30T04:00:00.000Z`。
  - 覆盖 op：`rules.autoArrangeToday`、`rules.sortedCommitted`、`rules.categoryOf`、`rules.archiveDay`、
    `rules.snapshotCommitted`、`rules.archivedCommitted`、`rules.consumedSlots`、`rules.reservedSlots`、
    `api.todayDay`、`stats.buildRope`、`stats.dailyFlow`、`stats.shiftDate`、`stats.totalPomodoros`、
    `api.settingsImport`。
  - 12 个状态里 11 个带 `dayArchive` 键、1 个不带（覆盖「没有归档键就不写入」的分支）。
- `core-expected-autoarrange.json`：`core-cases-autoarrange.json` 逐例的期望输出数组。
  **期望值由 Android（Java）侧产出，Java 是权威语义**；C# 必须逐字节一致。
- 各 JSON 文件内的 `_comment` 为阶段0 生成时写入的历史说明（含旧生成脚本名），属冻结内容，不回改。

## 归一化规则（比较前对 C# / Java 实际输出执行）

1. 对象键按字典序（UTF-16 码元序）排序后递归遍历。
2. 剥离路径 `state.today.notes` 与 `state.sync`（含 `state.sync.*`）。
3. 匹配 `^[amu]_[0-9a-z]+$` 的字符串（随机 uid）按首次出现顺序替换为 `<ID#1>`、`<ID#2>`…；
   每个 case 独立计数。
4. 规范化 JSON 比较时，整数型数字统一输出为十进制整数（`25` / `25.0` 等价），
   其余数字按最短往返形式；字符串/布尔/null 按标准 JSON 转义。
5. `ok:false` 的用例同时比较 `error` 文案与最终 `state`。

## 对称字段级 LWW 合并契约（C# / Java 各自实现必须一致）

信封：`{ value: object|null, updatedAt: string|null, fieldUpdatedAt: { [field]: string } }`。
`null` 信封表示实体不存在；`value === null` 表示删除墓碑。字符串时间戳为定长 ISO，
字典序即时间序（比较按 UTF-16 码元序）；缺失视为比任何字符串都小。

1. 归一化：`fieldUpdatedAt` 只保留字符串值、键按字典序；`updatedAt` 非字符串视为 `null`。
2. 一方为 `null`：返回另一方的归一化信封（不补字段时间戳）；双方都 `null` 返回
   `{ value: null, updatedAt: null, fieldUpdatedAt: {} }`。
3. 双方都是墓碑：`{ value: null, updatedAt: max(a.updatedAt, b.updatedAt), fieldUpdatedAt: {} }`。
4. 一方墓碑 D、一方有值 V：比较实体级 `updatedAt`：
   - 若 `V.updatedAt` 是字符串且（`D.updatedAt` 非字符串或 `V.updatedAt > D.updatedAt`）→ 值复活：
     对 `V.value` 每个键（按键字典序）填 `ft[k] = V.fieldUpdatedAt[k]`（若是字符串），
     否则 `V.updatedAt`（若是字符串），否则省略该键；
     返回 `{ value: V.value, updatedAt: max(V.updatedAt, maxOfFieldTs(ft)), fieldUpdatedAt: ft }`。
   - 否则（时间戳相等、双方都缺失、或 D 更晚）→ 墓碑胜：`{ value: null, updatedAt: D.updatedAt, fieldUpdatedAt: {} }`。
5. 双方都有对象值：键取并集按键字典序，逐字段：
   - 字段只在一方：取该方值；字段时间戳 = 该方 `fieldUpdatedAt[f]`（若是字符串），
     否则该方 `updatedAt`（若是字符串），否则不记时间戳。
   - 双方都有：比较字段时间戳（`fieldUpdatedAt[f]`，缺失视为最小）；更晚者胜；
     相等（含都缺失）时比较 `canonical(值)` 的 UTF-16 字典序，较大者胜；值完全相等任取。
     胜方字段时间戳若是字符串则记入 `outTs[f]`。
   - 输出 `value` = 合并后对象；`fieldUpdatedAt = sorted(outTs)`；
     `updatedAt = max(maxOfFieldTs(outTs), a.updatedAt, b.updatedAt)`。
6. `canonical(value)`：`null`→`null`；数字用 JSON 最短表示；布尔/字符串用 JSON 字面量；
   数组 `[v1,v2,...]` 保持顺序；对象键按字典序 `{"k":v,...}`。
7. 结果不包含 conflicts 字段；同一对信封无论谁先谁后结果必须完全一致（交换律），
   且与已有合并结果再合并保持不变（幂等）。

## 快照级对称合并（MergeSnapshots）与删除级联清理

路径映射 `{ path: envelope }` 按路径并集逐路径执行上述 `MergeEnvelope`（字典序遍历），再执行确定性清理：

1. 若某活动 `activityList/<id>` 合并结果为墓碑（`value === null`）：
   - `today/committed/<id>` 若存在且为值，改为墓碑
     `{ value: null, updatedAt: max(committed.updatedAt, activity.updatedAt), fieldUpdatedAt: {} }`；
   - `today/currentActivityId` 若值为 `{ currentActivityId: "<id>" }`，改为
     `{ value: { currentActivityId: null }, updatedAt: max(cur.updatedAt, newFieldTs), fieldUpdatedAt: { currentActivityId: newFieldTs } }`，
     其中 `newFieldTs = max(cur.fieldUpdatedAt.currentActivityId, activity.updatedAt)`（均为空则省略该字段）。
2. 清理只依赖双方输入，交换律与幂等性同样必须成立。

## 生成与维护（阶段4 起：静态冻结）

- 生成链已随阶段4 移除：`tools/golden/generate.js`、`tools/golden/symmetric-merge.js`、
  `windows/tools/parity/` 与旧 `server/` 均不在仓库中。本目录四类冻结夹具**只读冻结**，不再由脚本重新生成；
  批次2b 起新增的 `core-cases-autoarrange.json` / `core-expected-autoarrange.json` 是一对**只追加**的用例
  （期望值由 Java 侧产出），既有四个文件零字节改动；
  如需查阅旧生成链，可从阶段0~3 的 git 历史（提交 `9ceb9d5`、`b226f21`、`89805d3`、`eaa4a04`）取回。
- 回放方：
  - Windows：`windows/tests/PomodoroPromise.Domain.Tests/GoldenTests.cs` 回放 `core-cases.json` + `core-expected.json`
    与 `core-cases-autoarrange.json` + `core-expected-autoarrange.json`（两个用例集各一个测试方法）；
    `SymmetricMergeTests.cs` 回放 `merge-vectors.json` 与 `snapshot-vectors.json`。
  - Android：`android/app/src/test/java/com/xy/promisepromise/GoldenCoreTest.java` 回放 68 个业务用例
    与批次2b 追加的 36 个用例（两个用例集各一个测试方法）；
    `sync/SymmetricMergeTest.java` 回放 25 条合并向量 + 4 条快照向量，并单独验证 canonical 决胜与数值 deepEqual。
- 两个平台单测通过 `android/app/build.gradle` 的测试资源目录直接引用 `fixtures/golden`（Android）与仓库相对路径（Windows），
  **不得修改夹具内容以迁就实现**；夹具变更只允许追加新用例文件，不动既有向量。
