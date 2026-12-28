# PLAN-18 回顾 / 设置 / 底栏重设计 + 计时页「水光玻璃」升级

日期：2026-12-28
用户要求：
1. 设计后面两个页面（回顾、设置）以及下面的底栏（"状态栏"即底部导航栏）；后面两个页面要和前面有区别、各有特色；
2. 每一个按键都要有动画，不要平面、要有立体感；
3. 计时页还是差一点感觉、整个页面太单调，"透明玻璃质感"没达到想要的效果；
4. 去看项目里放的参考项目（cungen/存根），看它的日历是怎么做出新奇效果的。

参考结论（已查）：
- 截图 images/android/r4/cg_calendar.png / cg_calendar2.png：日历是一块大玻璃面板，面板内铺满流动的**水光焦散网纹**（像泳池水底光网），日期格是半透明**液态玻璃小方块**（带亮边/折射感），选中日高亮 + 红色下划线；外框是粗亮边 + 大圆角 + 落影。
- 参考包内资产：assets/flutter_assets/shaders/water.frag、liquid_glass.frag（Impeller IPLR 编译二进制，无法直接读源码）；strings_all.txt 有 _WaterSurface / _WaterPoolState / WaterRipple / liquid_glass / glass_stretch / _GlassStretchState / _CalendarScreenState。
- 视觉语言 = 水面波纹/水光焦散 + 液态玻璃（通透填充 + 亮边折射 + 镜面高光 + 落影）。本项目用纯 Canvas/BitmapShader 复刻该效果（不依赖 API 33 RuntimeShader，minSdk 30 全兼容）。
- 参考底栏：磨砂玻璃胶囊 + 高光圆钮/滑块。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口；不加 Gradle 依赖；不 commit / restore / clean；不改 Windows 端；不改清单页 / 任务详情页 / 任务详情逻辑；计时页只改视觉不改计时/打断/联动逻辑。
- Tomato Focus 单色板：不新增 color token（不改 colors.xml / values-night）；透明度一律 Paint.setAlpha / Color.argb(alpha, existing) 派生；禁止 #RRGGBB。正文/数字文字保持既有 token 与可读性（ink / muted_ink / stat_text 等），水光/焦散只作底层或极低 α 叠加，不得压过文字。
- strings.xml 可少量新增（CRLF），优先复用既有字符串。
- 保留所有既有 id（theme-shots 依赖）：
  * 回顾：review_scroll、review_header、card_calendar、glass_calendar、day_summary_ticket、tv_summary_day、tv_summary_weekday、tv_day_summary、review_stats、stat_avg_daily / stat_avg_per_activity / stat_avg_lead（含 _label）、rope_card、tv_rope_stamp、rope、card_records、record_container、review_stages、stage_tabs_container、stage_tabs、btn_tracked / btn_recorded / btn_processed / btn_visualized、stage_indicator、review_status。
  * 设置：settings_header、row_account、tv_avatar、tv_account_name、card_prefs、row_timer、tv_timer_summary、row_sync、tv_sync_summary、sw_background_ring（保持 SwitchCompat + 现有监听逻辑）、card_data、row_export、row_import、card_about、row_about、tv_about_version。
  * 底栏：root、container、nav_shell、nav_indicator、nav、nav_list、nav_today、nav_review、nav_settings（保留 BottomNavigationView 结构）。
- 保留既有接口契约：GlassCalendarView 的公开 API（含 setOnDaySelectedListener / setDayCounts / setRecords / getSelectedDate 等，以现状为准全部保留）；ReviewFragment 四步按钮请求链路；SettingsFragment 行跳转 / 开关 Prefs+PomodoroService 逻辑；MainActivity 的 #041 弹簧指示器与 inset 处理。
- 行尾：按各文件实际既有行尾检测并保持（fragment_review.xml / ReviewFragment.java / GlassCalendarView.java / fragment_settings.xml / SettingsFragment.java / fragment_today.xml / TodayFragment.java / TimerRingView.java / PLAN-18.md 以实际为准；MainActivity.java / SPEC.md / activity_main.xml? / strings.xml / LiquidButtonDrawable.java / TimerAmbientView.java 为 CRLF；新增文件 CRLF）。
- SPEC.md 只追加（§28.1 ~ §28.5），删除列 0。
- 性能与动画契约：尊重 Motion.animationsEnabled()（关闭画静态终态）；不可见/detach 停 ticker 与动画器；onDraw 不分配对象；Bitmap/Shader/Paint/Path/Matrix 字段缓存；只能当前可见页面的动画在跑；每个新页面抽测 dumpsys gfxinfo。
- 所有可点按键都必须有按压/点击动画（缩放/下压/涟漪/弹簧/高光至少其一），并保留点击语义与无障碍。

## 1. 共享「水光玻璃」引擎（L1 内先做，L2/L3/L4 复用）
- 新增 ui/GlassCausticDrawable.java（CRLF）：程序生成一张 512×512 可平铺的水光焦散网纹 Bitmap（一次生成缓存；多频正弦域扭曲求和取零交叉亮线 + 柔化背光，亮线呈不规则网格）；支持 tint 取既有 token 色（白色纹理 + tint 替换色相保留 alpha 即可）；内部 2 层 BitmapShader（不同缩放/旋转角/漂移速度与方向 + 慢呼吸）；Animatable + setVisible 控制单 ticker；提供 setIntensity(alpha)、setSpeed(倍率)、setTint(color)；draw 时仅 1~2 次 drawRect（调用方负责 save/clip）；关闭动画时静态帧；onDraw 不分配。
- 新增 ui/GlassPanelDrawable.java（CRLF）：可复用的"液态水光玻璃面板"Drawable（作为 View 背景或由自绘 View 调用），参数：圆角、填充色与透明度、强调色（tint）、是否带焦散（强度）、是否厚底（3D 底唇 dp）、落影强度、亮边强度、周期扫光、是否可按压。层次由后到前：
  落影（多层柔影）→ [厚底 lip，下移 4~6dp，较深色] → 半透明玻璃填充（上亮下深渐变 + 强调色浅染）→ 裁剪在圆角内的焦散层（低 α）→ 顶部弧面高光 + 左上镜面椭圆高光 → 底部内阴影 + 底部内反射 → 亮边 rim（左上最亮→右下柔，1.5~2dp）→ 周期斜向扫光 → 外发光。
  按压支持：setPressed（正面下压、厚底收窄、落影收紧、从 hotspot 起内发光，松开弹性回位）；setHotspot 记录指尖位置；setVisible/stop 清理瞬态动画；可设 setLift 用于悬浮状态。颜色全用 token + alpha。
  （两类的具体拆分/命名小A可微调，但 L2/L3/L4 必须复用同一套实现。）

## 2. L1：回顾页 =「水光月镜」（Review）
特色：冷调水光玻璃世界（indigo / teal / stat_text 冷色系 + 流动水光 + 气泡），明显区别于清单/计时的暖纸花园。
1) 页面背景：新增 ui/ReviewBackdropDrawable.java（CRLF；或用 PageBackdropDrawable 扩展模式，但不改其他页面默认行为）：冷调渐变（header_end → indigo_soft → tile_indigo/paper 低对比过渡，保证 ink 文本对比度）、3~4 枚冷色柔光水团（indigo / stat_text / teal / deep，低 α 漂移呼吸）、1~2 条流动水光焦散带（复用 GlassCaustic，低 α，铺在中上/底部）、8~10 枚上浮气泡（半透明圆 + 左上亮弧 + 小高光点，缓漂）、少量星芒；review_scroll 滚动视差；启停遵守可见性/动画开关。fragment_review.xml 根背景改由 ReviewFragment 设置该 Drawable。
2) 日历卡 → 水光玻璃板：card_calendar 改由 GlassPanelDrawable 作背景（圆角约 28dp、强调 indigo、带焦散/亮边/落影/周期扫光；去掉纯白 PP.Card 观感，但内部 padding 与内容结构保持），面板轻浮 ±2.5dp / 6s，拖动/切月时轻 3D 倾斜（rotationX/Y ≤ 4°，松手回弹，纯视觉）。保留 card_calendar / glass_calendar id。
3) GlassCalendarView 升级（保留全部公开 API 与行为：点选、切月、fling、记录点、今天呼吸、入场、动画开关）：
   - 日期格改液态玻璃小块：圆角 12dp 半透明玻璃（card α 约 145~175 + 顶部高光 + 底部内阴影 + 细亮边 + 软影），有记录/今天加柔光；每格都有按压动画（按下 scale 0.92 弹簧回弹 + 小水波光圈）；
   - 选中日：高亮玻璃块（tomato_soft 染 + tomato 描边 + 微抬升 scale 1.06 + 下方 tomato 短横滑动指示），保留 500ms 弹簧滑动 + 脉冲光圈，追加一次小水花（2~3 光点扩散淡出）；
   - 切月：保留 3D 透视滑动 + 网格错峰淡入；月标题换月时轻滚动/淡入；上/下月按钮改 3D 玻璃圆钮（按压回弹 + 图标轻位移 + 扩散光圈）；
   - 水光焦散在面板内、日期文字之下流动（峰值 α 约 60~80），不能影响数字可读性；
   - 星期标题与日期文字字号/颜色保持可读（ink/muted_ink/tomato_text）。
4) 日历下方各组件的立体化与按键动画（保留全部 id 与 ReviewFragment 逻辑）：
   - day_summary_ticket：升级为 3D 立体票根/玻璃卡（厚底 + 落影 + 按压回弹；日期切换时 3D 翻牌淡入，tv_summary_day 数字切换滚动）；
   - review_stats 三张统计小卡：悬浮玻璃小块（错峰轻浮 + 按压回弹 + 入场 3D 上浮/数值淡入）；
   - rope_card（深蓝）：深色水光玻璃板（低 α 焦散 + 亮边 + 内发光），tv_rope_stamp 盖章入场保留并增强；
   - card_records：行（item_record.xml）改玻璃条（立体 + 按压回弹 + 入场错峰）；
   - 四步按钮 btn_tracked / btn_recorded / btn_processed / btn_visualized：3D 果冻按键（按下压缩 + 高光 + 涟漪，松手弹簧；选中态高亮/过渡）；TabsIndicatorView 下划线滑块升级为液态玻璃滑块（高光 + 弹性 + 光晕）；stage_tabs_container / stage_indicator / review_status 保留；
   - 所有可点区域（日期格、上下月、四步按钮、记录行若可点）必须有按压反馈动画。
5) 入场：页头/日历板/摘要/统计/票根/记录/四步错峰 3D 上浮淡入；尊重动画开关。
6) 完成后：构建 + 68 单测 + 对比度 + SPEC §28.1 + PLAN 记录。

## 3. L2：设置页 =「琥珀立体按键台」（Settings）
特色：暖琥珀色立体"控制台/工具盒"，与暖纸花园（清单/计时）和冷调水光（回顾）都不同；每一行都是可按下的 3D 液态键帽。
1) 背景：新增 ui/SettingsBackdropDrawable.java（CRLF）：暖琥珀渐变（header_start / tile_amber → paper，低对比）、3 个大柔光琥珀/番茄光团慢漂、极缓旋转的柔光扇（sweep 光带）+ 少量漂浮星点，ScrollView 滚动视差；启停同契约。fragment_settings.xml 根背景由 SettingsFragment 设置。
2) 分组卡（row_account、card_prefs、card_data、card_about）：改 3D 厚底玻璃板（GlassPanelDrawable：琥珀调、厚底 4~5dp + 落影 + 亮边 + 低 α 焦散微光），入场错峰 3D 上浮，面板轻浮 ±1.5dp。
3) 每一行（row_account / row_timer / row_sync / row_export / row_import / row_about）改 3D 键帽：保留 id 与点击逻辑；按压 = 下压 + 缩放回弹 + 涟漪/内发光（可给每行设 GlassPanelDrawable 或 Motion.pressSquash + 按压态背景）；行前图标升级为 3D 玻璃圆徽章（渐变底 + 亮边 + 落影 + 高光点，按组配色：账号 tomato、计时 tomato/amber、同步 indigo、数据 teal、关于 amber），徽章错相待机呼吸，点击时 Q 弹/微转；右侧 chevron 按下时右移 3dp 回弹；当前值文本变化时轻淡入滑动。
4) sw_background_ring：保持 SwitchCompat 与全部逻辑（id 不变）；自定义 track / thumb 为液态滑轨 + 3D 玻璃球拇指（高光 + 落影），开关切换时滑块带弹性/徽章轻弹；整行按压反馈。
5) settings_header：保持紧凑页头与既有文案，可加 3D 玻璃装饰徽标/星芒（不抢戏、不增高度）。
6) 入场：卡片错峰 3D 上浮；尊重动画开关。导出/导入/跳转/权限/开关逻辑全部不变。
7) 完成后：构建 + 单测 + 对比度 + SPEC §28.2 + PLAN 记录。

## 4. L3：底栏「悬浮液态玻璃 Dock」（MainActivity / activity_main.xml / 新 drawable）
1) nav_shell 背景改动态玻璃 Dock（新 ui/NavDockDrawable.java，CRLF，可复用 GlassPanel/GlassCaustic 逻辑）：圆角 34dp、磨砂半透明白玻璃（保持图标与文字对比度，底够亮）、内部极低 α 缓慢流动水光焦散、亮边（左上最亮）、外落影 + 底部接触影、每 6~8s 一次斜向扫光；整体极缓浮动 ±1.5dp / 5.2s（用 translationY，不能改 margin/layout）。
2) nav_indicator 改「液态玻璃滑块」（新 ui/NavIndicatorDrawable.java，CRLF）：半透明卡白 + 顶部高光 + 亮边 + 柔光外晕 + 内部微焦散；保留 MainActivity 现有 #041 弹簧位移 + stretch；切换时追加 burst()（液滴涟漪/光晕 400ms）+ 方向性轻挤压（scaleY 0.94→1 回弹）；静息轻呼吸光晕。
3) 四个导航项（保留 BottomNavigationView 与既有选中逻辑）：
   - 取到 4 个 item view（遍历 BottomNavigationView 子层）为每项加按压反馈（按下 scale 0.90 + 回弹）与选中动画（选中图标上抬 2dp + 弹簧过冲 + 轻旋转/缩放），label 过渡沿用现 tint；
   - 不可破坏 tab 切换、无障碍朗读、选中态；nav / nav_list / nav_today / nav_review / nav_settings 等 id 保留。
4) 底部 inset 处理（nav_shell marginBottom / container paddingBottom）不得破坏；颜色只用既有 token。
5) 完成后：构建 + 单测 + 对比度 + SPEC §28.3 + PLAN 记录。

## 5. L4：计时页「水光玻璃」升级（TimerRingView / TimerAmbientView / LiquidButtonDrawable）
解决"太单调 / 透明玻璃质感不足"：用参考的水光焦散 + 真通透玻璃层次。
1) 圆环玻璃盘 → 水光玻璃透镜（TimerRingView）：
   - 盘底由不透明 card α216 改为更通透的磨砂玻璃：纵向渐变 card α 约 165（上）→ 135（下）+ 轻微 indigo_soft/teal 冷调底光（保证 ink 数字高对比）；
   - 盘内加流动水光焦散（复用 GlassCaustic 的位图/着色逻辑；白色高光 tint，裁剪在圆盘内，α 峰值约 36~48，12~16s 慢漂），位于文字与番茄苗之下；末段泛红时焦散可转暖；
   - 玻璃盘边缘折射感：外缘 2.2dp 亮弧（左上 on_primary α≈230 → 右下 0）+ 内圈 1.2dp 细亮线（on_primary α≈120）+ 顶部内阴影带（line_strong α≈46）+ 底部内反射（on_primary α≈80）；
   - 大镜面高光片：盘内左上椭圆柔光（on_primary α 60→0）缓慢呼吸 + 小高光点；
   - 盘内 3~4 枚上浮小气泡（r 1.5~3dp，亮环 + 高光点，4~7s 错相，α ≤ 70，贴近盘缘不压数字）；
   - 排版/逻辑不变（类型/倒计时/状态/番茄苗；每秒脉冲、最后 60s、10s 心跳泛红、蝴蝶、叶云等全部保留）。
2) 背景更丰富（TimerAmbientView 增强）：
   - 加 5~6 枚「玻璃水泡」：半透明圆（on_primary 低 α 填充）+ 左上亮弧 + 高光点 + 下方柔影，r 6~18dp，缓慢上浮/横漂 + 轻摆（周期 14~22s），做出有体积的玻璃球景深；
   - 加大水光焦散：环周围与中下部叠加 1~2 层缓慢流动的焦散光带（GlassCaustic，α 约 24~34）；
   - 现有背光/极光/涟漪/草坡/流云/光尘/星芒/前景光斑保留，色彩可略加饱和（番茄/琥珀/靛蓝光团 α 适度上调，仍不压环形主体）。
3) 按钮玻璃再强化（LiquidButtonDrawable）：
   - 正面裁剪内叠加流动水光焦散（GlassCaustic 低 α 约 40，flowBoost 同步）+ 现有液带/光斑/气泡/亮边；
   - 强化顶部玻璃亮边（1.2dp on_primary α≈200 上缘细线）+ 右下内圈反光；
   - 加 1 枚慢移的透镜高光椭圆（on_primary α 50~70 沿上缘慢移）增强通透感；
   - 保留所有状态（番茄/深蓝/urgent/按压内发光/厚底/落影/契约/静态终态）。
4) 性能：复用共享 512 位图 + BitmapShader；onDraw 不分配；计时页 gfxinfo 复测。
5) 完成后：构建 + 单测 + 对比度 + SPEC §28.4 + PLAN 记录。

## 6. L5 验收（主线）
- 每步后跑：:app:assembleDebug :app:testDebugUnitTest（68 tests）、node tools/contrast-check.js（0/0）、git diff --numstat docs/SPEC.md 删除列 0、grep 无 #RRGGBB、无新增 token、行尾。
- 模拟器实拍：回顾页首屏两帧（~1.2s 间隔，确认水光焦散/气泡在动）、点日期/切月/按四步按钮帧、滚动看统计/票根/记录；设置页首屏两帧、按行帧、切开关帧、底部关于行；底栏各 tab 切换 + 按压帧；计时页空闲/运行/末段（焦散玻璃盘 + 水泡 + 按钮）。逐图目检文字可读性；各页 dumpsys gfxinfo 抽测。

- L1 实施记录（小A，2026-12-28）：回顾页「水光月镜」+ 共享水光玻璃引擎。共享引擎（§1，L2~L4 复用）：新增 ui/GlassCausticDrawable.java（CRLF，512×512 static 共享焦散位图 + 2 层错速 BitmapShader + PorterDuffColorFilter tint + Animatable 单 ticker + drawAt 共享时间；默认 intensity 80 / tile 240dp）、ui/GlassPanelDrawable.java（CRLF，3 层落影 + 厚底 lip + 玻璃填充 + 裁剪焦散 + 高光 + 内阴影/内反射 + 按压 hotspot 内发光 + 亮边 + 周期扫光 + 外发光；链式 setter；按压 130/380ms；实现 getOutline）、ui/JellyButtonDrawable.java（CRLF，3D 果冻按键：落影 + lip 2.6dp + 玻璃面 card α222/196/174 + 选中 tomato α74 叠加 + 双圈涟漪 460ms + 选中外发光；按压 110/380ms；选中过渡 240ms）、ui/ReviewBackdropDrawable.java（CRLF，冷调渐变 + 4 水团 + 2 焦散带 + 9 气泡 + 4 星芒，setScrollOffset 视差 0.12/0.10/0.18/0.05）。GlassCalendarView.java（CRLF）：日期格改 12dp 液态玻璃块（card α176/156/142 + 高光 + 内阴影 + on_primary α196 亮边 + ink α26 软影），记录 indigo 柔光 / 今天 tomato 呼吸柔光（22+54×breathe），按压 scale 0.92 + 40dp 水波光圈 + 360ms spring，选中日由下层 36dp SelectionBlockView（tomato 染 + 1.6dp 描边）呈现，追加 14×2.5dp tomato 短横（y=cy+17.4dp）+ 3 枚小水花，切月保留 ±44dp/420ms/rotationY 8° + 按行 +14ms 错峰淡入，标题淡入 5dp 上移 260ms，上/下月改 44dp 3D 玻璃圆钮（lip 2.4dp + indigo 光圈 420ms），面板内渐层焦散 intensity 72 裁切圆角 18dp，新增 OnTiltListener（拖动 >4dp 归一化 −1..1，shiftMonth ±0.55 脉冲 150ms 归零）；公开 API / 行为全保留。ReviewFragment.java（CRLF）+ fragment_review.xml（LF）+ item_record.xml（LF）：根背景换 ReviewBackdropDrawable；卡片全部改 GlassPanelDrawable（card_calendar r28 α196 caustic34 lip5 sheen6800；ticket r20 paper α224；chips r18 card α178；rope r26 dark deep α242 caustic30 sheen7600；records/stages r24 card α186；stage_tabs r18 card α150），elevation 0；review_scroll OnTouchListener 统一驱动非可点击卡片按压（缩 0.975/0.95，MOVE >14dp 取消）；四步按钮改 AppCompatButton + JellyButtonDrawable（setSelected 驱动，attachScaleBounce 0.94）；记录行独立 r14 玻璃条 + 3D 错峰入场；入场 0/65/135/190+i×48/330/380/430/480+i×44ms enterUp3D + 120ms sheen + 720ms 盖章 + 820ms ambient；轻浮（日历 ±2.5dp/6s、chips ±1.35dp）；倾斜 ≤4°；tv_summary_day 改 OdometerTextView + 3D 翻牌（rotationY 24→0 / 340ms spring）；盖章增强（scale1.5 / −24° / 460ms）；生命周期启停完整。TabsIndicatorView.java（LF）：液态玻璃滑块（tomato 双层光晕 + 渐变胶囊 + on_primary α148 高光带 + 镜面点 α175 + ink α52 内阴影 + 0.8dp 亮边），保留 bind/setActive。docs/SPEC.md（CRLF，仅追加 §28.1）。未改 colors.xml / values-night / strings.xml / 业务层 / 其他页面 / Windows 端；未加依赖；未 commit / restore / clean。偏差：① 新增第 4 个 Drawable（JellyButtonDrawable）承载四步按钮 3D 果冻按键，四步按钮 XML 标签由 MaterialButton 改 AppCompatButton（id / 样式保持）；② 非可点击卡片按压不用子 View OnTouchListener（ScrollView 内非 clickable 子 View 丢 UP 会卡住），改由 review_scroll OnTouchListener 坐标命中统一驱动；③ 静态面板（ticket / chips / records / stages / tabs tray / 行）关闭 caustic 与扫光以避免无谓 ticker；④ 记录行入场由 staggerIn 升级为 enterUp3D（仍只对新行播放）。验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动/新增文件 grep 无硬编码色值（仅 lucian 注释编号）无新增 color token；行尾：新增 4 个 Drawable + GlassCalendarView / ReviewFragment / SPEC.md CRLF，TabsIndicatorView / fragment_review.xml / item_record.xml / PLAN-18.md LF。

- L2 实施记录（小A，2026-12-28）：设置页「琥珀立体按键台」。新增 ui/SettingsBackdropDrawable.java（CRLF，暖琥珀渐变 header_start → tile_amber → paper；SweepGradient 旋转柔光扇 120s/圈 + 3 光团 + 5 星芒；setScrollOffset 视差 0.10 / 0.05 / 0.16；单 ticker + setVisible / stop；静态 t=0）、ui/GlassBadgeDrawable.java（CRLF，3D 玻璃圆徽章：双层柔影 + 厚底 lip + 浅色玻璃径向球面 + 椭圆高光 + 内阴影 + 亮边 + 高光点 / 四角星 + 随 breath 外光环；setAccentColor / setBreath / setStarMark）、ui/LiquidSwitchDrawable.java（CRLF，Track 50×28dp 胶囊：关闭米色凹槽 / 打开 tomato→amber 液态渐变 + 高光 + 柔光 + 亮边，220ms 过渡；Thumb 28dp 3D 玻璃球：落影 + 白色玻璃球面 + 高光 + 内阴影 + line_strong / tomato 边 + 柔光，220ms 过渡 + 300ms Q 弹放大；setVisible / stop）。ui/SettingsFragment.java（CRLF）：根背景改 SettingsBackdropDrawable（XML 根去 bg_page_gradient）；settings_scroll 监听视差 + 后台响铃行按压命中；分组卡 GlassPanelDrawable（row_account r22 card α204 accent tomato lip4.5 caustic26 amber sheen7200；prefs / data / about r22 card α200 accent amber lip4.5 caustic24/24/22 amber；elevation 0）；6 行键帽 GlassPanelDrawable（r16 card α178 lip1.9 shadow0.48 rim0.66，accent timer amber / sync indigo / export teal / import teal / about amber / bell amber）；行按压缩放 0.975 / 110ms + 弹回 380ms spring，徽章 1.10 / 6° 120ms + 弹回 420ms，chevron 右移 3dp / 回弹 320ms，后台响铃行经 scroll 命中 + switch OnTouchListener 驱动 setPressedState；图标换 GlassBadgeDrawable（账号 tomato 40dp 托环 + 32dp tv_avatar；timer tomato / sync indigo / export·import teal / about·bell amber；页头 18dp amber 星芒）；单 ambient（卡片 ±1.5dp 错相 6.0/6.6/6.2/6.8s；7 徽章 ±0.7dp + setBreath 呼吸；页头 ±10° / 7.5s）；sw_background_ring 保留 SwitchCompat + 原监听逻辑，改 stagger 滑轨 / 玻璃球拇指 + setSwitchMinWidth 50dp / setThumbTextPadding 0 / 清 tint，切换加开关挤压回弹 + 铃铛 Q 弹；摘要 / 版本文本变化 220ms 淡入 + 4dp 上滑；入场 enterUp3D 0/70/140/210/280ms + 140ms sheen + 520ms ambient；生命周期 onStart / onStop / onDestroyView 完整。res/layout/fragment_settings.xml（CRLF）：根背景移除、新增仅供动效 id（settings_scroll / iv_header_badge / badge_account / iv_icon_* / iv_chevron_* / row_background_ring）、行 padding 10/16dp + 上下 margin 4dp、卡片 paddingBottom 10dp、移除 3 条行间分隔线，既有 id 与文案全部保留。docs/SPEC.md（CRLF，仅追加 §28.2）。未改 colors.xml / values-night / strings.xml / 业务层 / 其他页面 / Windows 端；未加依赖；未 commit / restore / clean。偏差 / 取舍：① 除指定 SettingsBackdropDrawable 外，另新增 GlassBadgeDrawable 与 LiquidSwitchDrawable 两个 Drawable 承载 3D 徽章与液态开关（Track / Thumb）；② row_account 卡片 accent 取 tomato（账号组配色），其余三张分组卡 amber，键帽 accent 按组配色；③ 移除 3 条行间分隔线改由键帽落影分隔；④ 行内边距与卡片 paddingBottom 微调以对齐 GlassPanel 厚底 / 落影的视觉中心（行高仍 64dp）。验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；新增 / 改动文件 grep 无硬编码色值、无新增 color token；行尾：新增 3 个 Drawable + SettingsFragment / fragment_settings.xml / SPEC.md CRLF，PLAN-18.md LF。

- L3 实施记录（小A，2026-12-28）：底栏「悬浮液态玻璃 Dock」+ L1 实拍小修（日历装饰光斑硬边）。
  - L1 小修：ui/GlassCalendarView.java（CRLF）onSizeChanged 暖光中心 (0.82w, 0.12h) / 半径 0.44w，冷光中心 (0.14w, 0.86h) / 半径 0.40w，RadialGradient 三段（中段 α24 / 18 淡出 → 透明）；drawDecorGlow 复用 causticClip 圆角路径（18dp）裁剪、paint α206 / 192；不再出现矩形硬边色块，其他 L1 行为不变。
  - 新增 ui/NavDockDrawable.java（CRLF）作 nav_shell 背景：34dp 圆角磨砂半透明白玻璃（nav_glass 混 on_primary / card / indigo 渐变，填充 α248 / 238 / 228）；3 层外落影（ink α30 / 18 / 10）+ 底部接触影（ink α34）；内部焦散 GlassCausticDrawable.drawAt（tint indigo、intensity 20、tile 150dp、speed 0.55）；顶部高光 + 左上镜面椭圆高光 + 底部内阴影 / 内反射；亮边 1.4dp（on_primary α250 → 116 → 190）；每 6.8s 斜向扫光（带 760ms / −16° / α84）；克制 indigo 外发光 α22；setVisible / stop 清理 ticker；动画关闭静态终态；onDraw 不分配。
  - 新增 ui/NavIndicatorDrawable.java（CRLF）作 nav_indicator 背景：圆角 min(28dp, h/2) 自适应 bounds；呼吸柔光外晕（tomato α10~22 / 2.8s）+ 2 层落影（ink α22 / 13）+ 半透明卡白填充（α248 / 238 / 224）+ 顶部高光 + 左上镜面高光 + 内阴影 / 内反射 + 亮边 1.3dp（on_primary α252 → 120 → 198）+ 微焦散（tint tomato、intensity 16、tile 110dp、speed 0.65）；burst(direction) 420ms：内部 canvas.scaleY 0.94→1（spring 过冲，clamp 0.93~1.02）+ 两圈错峰扩散涟漪（tomato / on_primary，0.80→1.0，方向性前移 0.04w）+ 裁在滑块内的前缘径向光晕（tomato α150→40→0）+ 外晕增强；不动 View scaleX（与 #041 stretch 兼容）；setVisible / stop 清理 ticker 与 burst；动画关闭无 burst 静态。
  - MainActivity.java（CRLF）：onCreate 设 navShell.setBackground(NavDockDrawable) + setElevation(0)、navIndicator.setBackground(NavIndicatorDrawable)；applyNavItemLayout 末尾 bindNavItems() 缓存 4 项 item view 并递归找图标 ImageView；每项 OnTouchListener（return false 不拦截点击）按压 scale 0.90 / 110ms Decelerate、松开 1.0 / 400ms spring；applyNavSelection 选中图标 translationY −2dp + scale 0.86→1（440ms spring 过冲），未选中 0 / 1（320ms spring），初始 / 恢复 / 选中 / 布局后同步并尊重动画开关；animateIndicator 动画开启且已定位时调用 navIndicatorDrawable.burst(方向)，#041 弹簧 / stretch / applyIndicator 不变；新增单 ValueAnimator 驱动 nav_shell translationY = sin(2πt / 5.2s) × 1.5dp（不改 margin / 高度 / inset），onStart 启动、onStop 停并归零；onStart / onStop 控制两个 drawable setVisible，onDestroy 停动画器与 drawable；inset / selectTab / showTab / 返回栈 / 登录跳转逻辑不变。
  - 文件：ui/NavDockDrawable.java / ui/NavIndicatorDrawable.java（新增 CRLF）、MainActivity.java / ui/GlassCalendarView.java / docs/SPEC.md（CRLF）、docs/PLAN/PLAN-18.md（LF）；activity_main.xml 未改（LF 不变）；未改 colors.xml / values-night / strings.xml / 业务层 / 其他页面 / Windows 端；未加依赖；未 commit / restore / clean。
  - 验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动 / 新增文件 grep 无 #RRGGBB、无新增 color token；行尾：新增 2 个 Drawable + MainActivity / GlassCalendarView / SPEC.md CRLF，PLAN-18.md LF。

- L4 实施记录（小A，2026-12-28）：计时页「水光玻璃」升级（L4）+ L3 实拍小修（A：底栏接触影硬条）。
  - A 小修：ui/NavDockDrawable.java（CRLF）底部接触影由 ink α34 实心圆角横条（4.4dp 高、硬边）改为 2 层单位径向渐变扁椭圆柔影：外层宽 0.46w × 高 0.88×底部留白、峰 α46，芯层宽 0.30w × 高 0.62×底部留白、峰 α40，中心 cy = contentRect.bottom − 0.2dp，两端 / 底部渐变到透明并收在视图 bounds 内，不再出现实心灰条与硬边；外落影 3 层保留。ui/NavIndicatorDrawable.java（CRLF，可选微调）亮边 1.3 → 1.5dp、rim α 252 / 120 / 198 → 255 / 146 / 214、静息外晕 α 10 + 12×breath → 14 + 15×breath、镜面 α160 → 176；契约 / burst / 动画不变。
  - 共享引擎：ui/GlassCausticDrawable.java（CRLF）新增包内 drawAt(canvas, timeSec, intensityScale)（0~1 强度倍率，不改自身 intensity / alpha 字段），复用同一 512 静态共享位图、2 层 BitmapShader 与字段矩阵，不分配对象；既有 draw / drawAt(canvas, timeSec) / 公开契约不变。
  - ui/TimerRingView.java（LF）：圆环玻璃盘改水光玻璃透镜——盘底磨砂玻璃纵向渐变 card α165 → 150 → 135 + 冷调底光（indigo α30 → teal α26 → 透明）+ 底部内阴影 line_strong α28；盘内焦散裁剪在 discPath 圆内（白色 on_primary 层 + 末段暖色 tomato 层，各 1 个 GlassCausticDrawable 共享 512 位图；intensity 42、tile 176 / 150dp、speed 0.62，共享 ambientSec 外部时间轴；强度倍率 0.38 + 0.62×energy，urgent 时白层 1 − 0.45×warmK / 暖层 0.55 + 0.45×warmK，warmK = 0.35 + 0.65×urgentBeat）；外缘 2.2dp SweepGradient 折射亮弧（左上 α230 → 右下 0）+ 内圈 1.2dp 细亮线（底部 α120）+ 顶部内阴影带 line_strong α46 + 底部内反射 on_primary α80（2dp + 1.2dp 细层，旧 α200 收轻）；左上椭圆大镜面高光（on_primary α60→0，4.6s 呼吸）+ 小高光点；盘内 4 枚上浮小气泡（r 2.9 / 2.0 / 2.5 / 1.6dp，周期 6.4 / 4.8 / 5.8 / 4.2s，盘缘 0.79~0.84 discR 四角，圆环 α≤66 + 高光点 α≤68 + 填充 α≤18，上浮 3.6~5.6dp + 微横摆）。排版 / 逻辑 / 卡片契约全部保留（类型 / 倒计时 / 状态 / 番茄苗、每秒脉冲、最后 60s、10s 心跳泛红、蝴蝶、叶云、已流逝细线、拖拽拖尾、3D 倾斜 / 轻浮、公开接口）。onDraw 不分配对象。
  - ui/TimerAmbientView.java（CRLF）：新增 6 枚玻璃水泡（r 10 / 17 / 6.5 / 13 / 8.5 / 15dp；on_primary 填充 α16 + 整圈轮廓 α38 + 左上亮弧 196° 起 108° α≤120 + 高光点 α≤110 + 下方柔影 line_strong α20；14~22s 周期上浮 / 横漂 12~28dp + 轻摆，stateDim 调制 0.70~1.0，视差 0.10）；新增 2 层焦散光带（白色 on_primary α30 tile 230dp speed 0.6，绕环 fy − 1.20r ~ fy + 1.28r；indigo α26 tile 280dp speed 0.5，0.62h ~ h 时间 +17s；按 stateDim 0.55~1.0、urgent ×1.06）；极光 α42 / 40 / 38 → 50 / 46 / 44、涟漪 α34 → 36、前景光斑峰值 22 / 18 / 20 / 16 / 14 → 25 / 21 / 23 / 18 / 15；onSizeChanged 设焦散 bounds；现有层次 / 状态 / 静态终态 / ticker 契约不变。
  - ui/LiquidButtonDrawable.java（CRLF）：正面裁剪内叠加流动水光焦散（tint on_primary、intensity 40、tile 96dp、speed 0.9，flowBoost 同步，alphaScale × (1 + 0.4×surge)）；顶部 1.2dp on_primary α 峰 200 玻璃亮边（水平渐变）+ 右下内圈反光弧（α72，14° 起 78°）+ 慢移透镜高光椭圆（α50~70 沿上缘 9.0s 往返，0.26w × 4.6dp）；保留液带 / 光斑 / 气泡 / 亮边 / 扫光 / 边缘流光 / 厚底 / 落影 / 全部状态与 Animatable 契约。
  - 文件：ui/GlassCausticDrawable.java / ui/NavDockDrawable.java / ui/NavIndicatorDrawable.java / ui/TimerAmbientView.java / ui/LiquidButtonDrawable.java（CRLF）、ui/TimerRingView.java（LF）、docs/SPEC.md（CRLF，仅追加 §28.4）、docs/PLAN/PLAN-18.md（LF，追加 L4 记录）。TodayFragment.java / fragment_today.xml 未改（视图内部升级，无需接线）；未改业务层 / 清单页 / 任务详情页 / 回顾页 / 设置页 / 底栏业务 / colors.xml / values-night / strings.xml / Windows 端；未加 Gradle 依赖；未 commit / restore / clean。
  - 验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动文件 grep 无 #RRGGBB、无新增 color token；行尾：GlassCausticDrawable / NavDockDrawable / NavIndicatorDrawable / TimerAmbientView / LiquidButtonDrawable / SPEC.md CRLF，TimerRingView / PLAN-18.md LF。
  - 偏差 / 取舍：① GlassCausticDrawable 增包内 drawAt(canvas, timeSec, intensityScale) 重载以支持按状态调强度；② TimerRingView 末段暖色焦散用独立 tomato tint 实例（不在 onDraw 每帧 setTint 以免新建 ColorFilter）；③ 盘底底部内反射按 §5 由旧 α200 收轻到 α80；④ NavDock 外落影 3 层保持原样，仅接触影改柔影；⑤ 应用可选微调 NavIndicator 亮边 / 外晕。
