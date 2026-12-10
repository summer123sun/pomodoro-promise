# 安卓 UI 自动化测试报告

- 执行时间：2026/12/10 23:53:25
- 设备：sdk_gphone64_x86_64
- 服务端：http://10.0.2.2:3019
- 脚本：android/tools/verify/ui-test.js（零依赖：adb + uiautomator dump + input tap）

## 汇总

**1 PASS / 6 FAIL / 共 7 条**

| 用例 | 名称 | 结果 | 证据 |
|---|---|---|---|
| C1 | 四个页面可达 | FAIL | 到达「清单」页后找不到 btn_add；今日OK / 清单缺btn_add |
| C2 | 图形化空状态出现 | FAIL | 今日页空状态=false；清单页空状态=false；清单页主行动按钮「新增第一个活动」=false |
| C3 | 新建活动 | FAIL | 没找到「UITest12362」；标题写入=true；对话框仍在=false |
| C4 | 勾选并提交今日承诺 | FAIL | 前置用例 C3 失败，跳过 |
| C5 | 回顾四阶段 | FAIL | review_status：跟踪 ○　记录 ○　处理 ○　可视化 ○ -> （已完成 0/4） |
| C6 | 设置保存生效 | FAIL | 保存后「番茄钟（分钟）」读回 = 25（期望 26） |
| C7 | 自绘控件无障碍朗读 | PASS | 计时环无障碍描述=剩余 0 分 0 秒；预估格无障碍描述=当前没有预估格（空态时按设计为空） |

## 执行前置（规避计时动画导致 dump 失败）

- 开测前通过 API 停表：HTTP 500
- 已在设备上把服务器地址配置为 http://10.0.2.2:3019（同步状态：已同步 rev=0 ｜ 待推送 0 条 ｜ 上次同步 2026-12-10T15:49:22.634Z）
- 截图：D:\summer\Pomodoro Promise\android\tools\verify\reports\shots\ui-test-final.png
- 系统动画已关闭：settings put global animator_duration_scale 0（同时验证「尊重移除动画开关」）
