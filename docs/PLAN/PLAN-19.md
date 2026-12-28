# PLAN-19 印章清除 + 页头精简 + 方框修复 + 水光日历重制 + 主题导航图标

日期：2026-12-28
用户要求（本轮全部 6 条）：
1. 所有印章去掉；
2. 回顾页与设置页顶部的页头文字去掉；
3. 修复 bug：每个页面都出现「按钮外面有方框」；
4. 回顾页日历的流动水动画不对，没有参考图那种效果；
5. 继续迭代优化：页面不要平面、要立体、要有动画特效（可按自主设计）；
6. 底部导航栏图标改成更符合主题的动物 / 植物元素。

参考图（用户附件，823×1462）：深色玻璃日历面板（大圆角 + 亮边）内铺满**白色碎冰 / 水光裂纹网纹**（泳池水底光网），
日期格为**乳白圆角玻璃块**（部分格内带小图标），选中格**抬升**并在下方带**红色下划线**，顶部为白色粗体「2027年1月」+ 右侧两个玻璃圆钮。

## 0. 边界
- 不改 engine / local / sync / account / model / service / net 的语义与接口调用；不加 Gradle 依赖；不 commit / restore / clean；不改 Windows 端。
- 不新增 color token（不改 values/colors.xml、values-night/colors.xml）；透明度一律 Paint.setAlpha / Color.argb(alpha, existing) 派生；禁止硬编码 #RRGGBB。
- 保留既有 id 与公开 API：GlassCalendarView 的 setOnDaySelectedListener / setOnTiltListener / setRecords / setDayCounts / getSelectedDate 等全部保留；
  回顾页保留 review_scroll、card_calendar、glass_calendar、day_summary_ticket、tv_summary_day、tv_summary_weekday、tv_day_summary、review_stats、
  stat_avg_*（含 _label）、rope_card、rope、card_records、record_container、review_stages、stage_tabs_container、stage_tabs、
  btn_tracked / btn_recorded / btn_processed / btn_visualized、stage_indicator、review_status；
  设置页保留 row_account、tv_avatar、tv_account_name、card_prefs、row_timer、tv_timer_summary、row_sync、tv_sync_summary、
  sw_background_ring、card_data、row_export、row_import、card_about、row_about、tv_about_version、settings_scroll；
  底栏保留 root、container、nav_shell、nav_indicator、nav、nav_list、nav_today、nav_review、nav_settings。
- 允许删除：review_header / settings_header / iv_header_badge（页头整体去掉）、tv_rope_stamp / tv_onboarding_stamp / tv_detail_stamp /
  tv_dialog_stamp / tv_mark_stamp / tv_interrupt_stamp / tv_today_sheet_stamp（印章），以及 StampView.java、bg_stamp_ring.xml。
  删除后必须同步清理所有 Java 引用，避免 NPE / findViewById 返回 null。
- 行尾以文件实际字节为准（activity_main.xml、fragment_review.xml、ic_nav_*.xml、SPEC.md 为 LF；fragment_settings.xml、strings.xml、
  MainActivity.java、GlassCalendarView.java 等为 CRLF）。新增文件与新增内容沿用所在文件既有风格。
- 动画尊重 Motion.animationsEnabled()；不可见 / detach 时停 ticker / 取消动画器；onDraw 不分配对象。

## 1. 诊断结论（本轮实测，模拟器 pp-pixel / API 37 / 1080×2340）
- **方框 bug（每页都有）**：底栏 BottomNavigationView（id=nav）背景为透明，但 activity_main.xml 给了 android:elevation="2dp" 与
  app:elevation="2dp"；透明背景导致 outline 退化为控件矩形，于圆角 Dock 外侧投出**矩形阴影框**，每页可见（实测裁剪图
  tmp/crop_nav_now.png、tmp/crop_nav_zoom.png）。nav_shell 的 android:elevation="@dimen/elevation_nav"（12dp）同理。
  另一处：回顾页 stage_tabs 容器背景 @drawable/bg_ticket_input 会在 4 个玻璃按钮外露出一圈框（实测 tmp/crop_stages.png）。
- **日历水光不对**：现为浅色玻璃 + 低 α 靛蓝「大理石纹」焦散（CAUSTIC_ALPHA=72f），没有参考图的**深色玻璃 + 高对比白色裂纹网**。
- **印章**：7 个布局 + 4 个 Java 类引用 StampView / bg_stamp_ring。
- **页头**：fragment_review.xml#review_header、fragment_settings.xml#settings_header（各含标题 + 副标题；设置页另有 iv_header_badge 徽标）。

## 2. 任务拆分与文件归属（避免并行写冲突）
- **T1（主线，负责人 MCode）**：水光日历重制 —— 新增 ui/CausticNetDrawable.java；重写 ui/GlassCalendarView.java 的板面 / 焦散 / 日期格 /
  选中态配色；fragment_review.xml + ReviewFragment.java 调整（去页头、去印章、卡片与票根重排）；docs/SPEC.md 追加 §29.x。
- **T2（小A）**：印章清除 + 设置页页头清除 —— 布局 activity_onboarding.xml / activity_task_detail.xml / dialog_activity.xml /
  dialog_mark.xml / sheet_interrupt.xml / sheet_today_stats.xml / fragment_settings.xml；Java ListFragment.java / TaskDetailActivity.java /
  TodayFragment.java / SettingsFragment.java；删除 ui/StampView.java 与 res/drawable/bg_stamp_ring.xml。
  （fragment_review.xml 与 ReviewFragment.java 归 T1，勿动。）
- **T3（小A）**：底栏主题图标 + 选中动效 —— res/drawable/ic_nav_list.xml / ic_nav_today.xml / ic_nav_review.xml / ic_nav_settings.xml
  与 MainActivity.java（图标 id 保持不变；新增选中图标待机微动效）。

## 3. 验收标准
- 6 条用户要求逐条可截图验证；
- 底栏不再出现矩形框；回顾页 4 个按钮外不再有框；
- 日历板面为深色玻璃 + 白色流动裂纹网纹，选中格抬升 + 红色下划线；
- ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest 通过（68 例 0 失败）；
- node tools/contrast-check.js 0 未达标 / 0 不一致；
- git diff --numstat docs/SPEC.md 删除列为 0；
- 模拟器实拍留档 images/android/r4/r19_*.png。## 4. 实施记录（2026-12-28）

### 4.1 交付内容（对应用户 6 条要求）
| 用户要求 | 落地情况 |
| --- | --- |
| 1. 所有印章去掉 | 删除 ui/StampView.java 与 res/drawable/bg_stamp_ring.xml；7 个布局中的印章节点全部移除（引导页 / 任务详情 / 新建任务弹窗 / 打断记录弹窗 / 打断选择弹层 / 今日统计弹层 / 回顾节奏卡）；引导页 1/2/3 编号徽章与打断弹层「内 / 外」徽章改为普通圆角色块；4 个 Java 类的印章引用同步清理 |
| 2. 回顾 / 设置页头去掉 | fragment_review.xml 的 review_header、fragment_settings.xml 的 settings_header（含页头玻璃徽标）整块删除，ReviewFragment / SettingsFragment 的字段、findViewById 与入场动画引用同步清理；两页顶部间距重排 |
| 3. 每页「按钮外方框」 | 根因是底栏 BottomNavigationView 透明背景 + 2dp elevation 产生矩形投影，越出圆角 Dock 四角；activity_main.xml 中 nav / nav_shell 的 elevation 全部归零；回顾页 stage_tabs 容器 bg_ticket_input 移除（4 个按钮外框消失） |
| 4. 日历流动水效果 | 新增 ui/CausticNetDrawable.java（可平铺周期 Voronoi 胞界亮丝纹理 + 3 层错速流动）；日历改为自绘深色玻璃板（圆角 26dp + 厚底 + 落影 + 亮边），白色裂纹网纹在其上持续流动；日期格乳白玻璃、选中块抬升 2.6dp + 红色短横下划线 |
| 5. 立体感与动画 | 深色玻璃板 / 抬升选中块 / 乳白日期块 / 流动网纹 / 圆角玻璃切月钮 / 底栏主题图标待机微动效（清单摆叶、计时呼吸、回顾振翅、设置摇花） |
| 6. 底栏图标动植物 | 清单 = 叶片、计时 = 番茄、回顾 = 蝴蝶、设置 = 六瓣花（24×24 单色矢量，LF 行尾），菜单 id / 标题 / 顺序不变 |

### 4.2 过程中的两个缺陷与修复
1. **板面被洗白（视觉回归）**：plateRimPaint 未设置 Paint.Style.STROKE（默认 FILL），「亮边」一步用白色斜向渐变把整块板填成半透明白 → 修复为构造时显式 STROKE + ROUND 连接；修复后深蓝灰玻璃与白色网纹恢复对比。
2. **底栏矩形框**：见 §1 诊断，根因为 nav 的 2dp elevation + 透明背景。

### 4.3 验证
- cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures）
- node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致
- git diff --numstat docs/SPEC.md → 1071 0（删除列 0）
- grep StampView / bg_stamp_ring → android/app/src 无残留；grep #RRGGBB → 改动文件无硬编码色值
- 回顾页 gfxinfo：425 帧 / 7s（约 61fps），Janky 1（0.24%），90th percentile 24ms，Missed Vsync 0
- 模拟器实拍：images/android/r4/r19_list.png、r19_timer.png、r19_review.png、r19_settings.png

### 4.4 按压水波纹方框修复（收尾验收补项）

**现象**：清单页长按中间帧（tmp/press_cards.png）显示「全部任务」卡片按下时在 22dp 圆角之外露出灰白色直角矩形。

**根因**：7 处布局使用 `android:foreground="?attr/selectableItemBackground"`。该系统 ripple 无 mask，按 View 矩形边界裁剪，不跟随背景 shape 圆角。

**修法**：新增 3 个带 mask 的圆角 ripple（bg_press_ripple_22 / _24 / _12），用圆角 shape 作 @android:id/mask 限定波纹轮廓，颜色统一 @color/glass_shadow；7 份布局的矩形前景全部替换，fragment_account.xml 的背景位使用改为 foreground 位。

**遗留清理**：strings.xml 删除 8 条无引用印章/页头字符串；GlassBadgeDrawable 删除已无调用点的 setStarMark 及 starMark 分支、starPath / buildStarPath。

**验收**：tmp/press_cards2.png（修复后）水波纹完整贴合圆角；tmp/stages_bottom.png 回顾页底部四步按钮与底栏 Dock 均无方形描边。

**验证**：assembleDebug + testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures）；contrast-check.js 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md = 1118 0。

**最终实拍**：images/android/r4/r20_list.png、r20_timer.png、r20_review.png、r20_settings.png。

### 4.5 第二轮用户反馈（2026-12-28）

用户四条意见：① 导航栏为什么在一个方框上面，不要方框，单独一个导航栏就够了；② 回顾页参考项目日历是透明玻璃质感、里面的水很清，我们这个材质和配色用的不对，看着很奇怪，不必全部借鉴但要有自己的特色，页面不平面又立体感、不突兀、切换流畅；③ 前面页面的水波纹看着很奇怪，删掉，换成符合项目特色的；④ 设置页很丑——框的设计没质感（可以在框上加东西，包括单独按钮加植物动物在框上的变化动画）、布局很丑（不要框上面叠加框）、配色违和要统一。

**分工**：T-A 设置页重设计、T-B 回顾页日历浅色玻璃重设计交小A（文件互不重叠）；底栏与各页背景装饰由主线完成。

**落地**：

1. 底栏去框：删除 ui/NavDockDrawable.java，nav_shell 背景转透明；选中指示器由超宽圆角矩形重写为 40dp 正圆玻璃珠（呼吸外晕 + 双层落影 + 玻璃珠本体 + 亮边 + 两圈圆形 burst 涟漪）；定位改为实测图标中心（getLocationInWindow），按 nav_shell padding 偏移平移。
2. 日历浅色玻璃：板体改半透明白玻璃渐变（页面背景可透出）+ 顶部高光 / 底部内阴影 / 内反射亮线 / 双层亮边 / 5 层落影；月标题、星期行、日期格配色随板体反相；选中块抬升 + tomato 描边 + 红色下划线保留。
3. 水纹重做：CausticNetDrawable 纹理由 Voronoi 胞界亮丝（碎冰裂纹）改为 5 组整数方向正弦波干涉场（等值线细亮水丝 + 大面积柔光），着色改 blend(indigo, on_primary, 0.42)、强度 62 → 44，得到清澈流动的水面折射。
4. 删除页面水波纹：计时页氛围 → 番茄园日光（暖色漫射光晕）；主按钮 → 番茄果肉高光；计时圆环 → 盘内果肉温润光（环绕游走）；回顾页背景 → 番茄园（4 片大叶影 + 3 枚番茄果）；回顾页 ropeCard 面板焦散关闭。
5. 设置页重设计：单层分组卡（bg_group_card）+ 组内平铺行 + 发丝分隔线，删除 10 个玻璃键帽面板；背景改纸色体系（暖纸渐变 + 植物光斑 + 纸纹颗粒 + 叶剪影）；4 张卡右上角骑边装饰（幼苗呼吸 / 叶片绕柄摆动 / 番茄果实呼吸 / 小鸟浮动点头，周期与初相全错开，由单一 ambient ticker 驱动）；行按压 scale 0.985 + 弹性回弹 + pivot 居中；徽章重写为纸感圆徽章。

**踩坑**：① Android 资源名不允许连字符，deco-settings-* 链接期必报 not found，统一改下划线；② 小A 任务执行期间主线的 assembleDebug 会因布局引用尚未落盘的 drawable 而失败，属预期竞态，待其交付后统一构建即可；③ Outline 无 setCircle(int,int,int) 签名，改用 setOval 表达正圆轮廓；④ helper 方法作用域内缺少 dp / aScale 变量，通过补参数与改用 density 解决。

**验证**：assembleDebug + testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md = 1118 0（删除列 0）；实拍 images/android/r4/r21_list.png、r21_timer.png、r21_review.png、r21_settings.png、r21_settings_scrolled.png。
