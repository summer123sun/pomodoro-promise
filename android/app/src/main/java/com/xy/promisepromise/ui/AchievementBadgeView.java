package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;
import com.xy.promisepromise.model.Achievement;

/**
 * 成就徽章图标（自绘）。
 *
 * 项目约定不引图片资源，所以 27 枚徽章不各配一张 vector：
 * 这里按「层级 + 判定口径」两个维度画：
 *   - 外形按层级分：起步是圆、稳进是圆角方、里程碑是六边形；
 *   - 内图形按判定口径分（番茄 / 峰值 / 时钟 / 连做 / 记录 / 任务 / 回顾 / 收敛 / 年 / 活跃 / 首次 AI / 首次导入）。
 *
 * 配色只取 res/values/colors.xml 里已有的 token，不写死任何色值：
 *   - 已解锁：层级底色（起步暖 tile / 稳进 indigo tile / 里程碑 tomato tile）+ 同族文字色；
 *   - 未解锁：去饱和灰底（line）+ 灰墨色锁形符号。
 * 承载信息的「图形对底色」比值都已在 tools/contrast-check.js 的配对表里核对过。
 */
public class AchievementBadgeView extends View {

    /* ---------------- 图形种类（按判定口径） ---------------- */

    private static final int KIND_TOMATO = 0;
    private static final int KIND_PEAK = 1;
    private static final int KIND_CLOCK = 2;
    private static final int KIND_BARS = 3;
    private static final int KIND_GRID = 4;
    private static final int KIND_CHECK = 5;
    private static final int KIND_FOUR = 6;
    private static final int KIND_CONVERGE = 7;
    private static final int KIND_YEAR = 8;
    private static final int KIND_SUN = 9;
    private static final int KIND_SPARKLE = 10;
    private static final int KIND_DOWNLOAD = 11;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    private int tier = Achievement.TIER_STARTER;
    private int kind = KIND_TOMATO;
    private boolean unlocked = false;

    public AchievementBadgeView(Context context) {
        super(context);
        init();
    }

    public AchievementBadgeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    /** 绑定一枚徽章（决定外形、图形与解锁态）。 */
    public void setAchievement(Achievement achievement) {
        if (achievement == null) return;
        this.tier = achievement.tier;
        this.unlocked = achievement.unlocked;
        this.kind = kindOf(achievement);
        invalidate();
    }

    /** 判定口径 → 图形种类。 */
    private static int kindOf(Achievement achievement) {
        Achievement.Definition def = Achievement.definitionOf(achievement.id);
        String metric = (def == null) ? "" : def.metric;
        if (Achievement.METRIC_EVENT.equals(metric)) {
            // 两条事件型成就都是 METRIC_EVENT，靠 id 分图形
            return "first_import".equals(achievement.id) ? KIND_DOWNLOAD : KIND_SPARKLE;
        }
        if (Achievement.METRIC_TOTAL_POMODOROS.equals(metric)) return KIND_TOMATO;
        if (Achievement.METRIC_DAILY_MAX.equals(metric)) return KIND_PEAK;
        if (Achievement.METRIC_MINUTES.equals(metric)) return KIND_CLOCK;
        if (Achievement.METRIC_STREAK.equals(metric)) return KIND_BARS;
        if (Achievement.METRIC_RECORD_STREAK.equals(metric)) return KIND_GRID;
        if (Achievement.METRIC_TASKS_DONE.equals(metric)) return KIND_CHECK;
        if (Achievement.METRIC_FULL_REVIEW.equals(metric)) return KIND_FOUR;
        if (Achievement.METRIC_CONVERGE.equals(metric)) return KIND_CONVERGE;
        if (Achievement.METRIC_YEAR_POMODOROS.equals(metric)) return KIND_YEAR;
        if (Achievement.METRIC_YEAR_ACTIVE_DAYS.equals(metric)) return KIND_SUN;
        return KIND_TOMATO;
    }

    private int color(int resId) {
        return ContextCompat.getColor(getContext(), resId);
    }

    /** 徽章底色：已解锁走层级色，未解锁走去饱和灰。 */
    private int tileColor() {
        if (!unlocked) return color(R.color.line);
        if (tier == Achievement.TIER_STEADY) return color(R.color.tile_indigo);
        if (tier == Achievement.TIER_MILESTONE) return color(R.color.tile_tomato);
        return color(R.color.tile_amber);
    }

    /** 徽章图形色：与底色同族；未解锁统一灰墨色。 */
    private int inkColor() {
        if (!unlocked) return color(R.color.muted_ink);
        if (tier == Achievement.TIER_STEADY) return color(R.color.stat_text);
        if (tier == Achievement.TIER_MILESTONE) return color(R.color.tomato_text);
        return color(R.color.warn_text);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = Math.min(getWidth(), getHeight()) / 2f - 3f * density;
        if (r <= 0) return;

        int tile = tileColor();
        int ink = inkColor();

        buildShape(cx, cy, r);
        fillPaint.setColor(tile);
        canvas.drawPath(path, fillPaint);
        if (unlocked) {
            strokePaint.setStrokeWidth(2f * density);
            strokePaint.setColor(ink);
            canvas.drawPath(path, strokePaint);
        }

        drawGlyph(canvas, cx, cy, r * 0.52f, ink);

        if (!unlocked) {
            // 锁形符号：先垫一层徽章底色把图形切开，再画锁
            float lx = cx + r * 0.52f;
            float ly = cy + r * 0.52f;
            float ls = r * 0.44f;
            fillPaint.setColor(tile);
            canvas.drawCircle(lx, ly, ls * 0.92f, fillPaint);
            drawLock(canvas, lx, ly, ls, ink);
        }
    }

    /** 外形：起步圆 / 稳进圆角方 / 里程碑六边形。 */
    private void buildShape(float cx, float cy, float r) {
        path.reset();
        if (tier == Achievement.TIER_STEADY) {
            rect.set(cx - r, cy - r, cx + r, cy + r);
            path.addRoundRect(rect, r * 0.34f, r * 0.34f, Path.Direction.CW);
            return;
        }
        if (tier == Achievement.TIER_MILESTONE) {
            for (int i = 0; i < 6; i++) {
                double a = Math.PI / 6d + i * Math.PI / 3d;
                float x = cx + (float) (r * Math.cos(a));
                float y = cy + (float) (r * Math.sin(a));
                if (i == 0) {
                    path.moveTo(x, y);
                } else {
                    path.lineTo(x, y);
                }
            }
            path.close();
            return;
        }
        path.addCircle(cx, cy, r, Path.Direction.CW);
    }

    /** 内图形（按判定口径）。 */
    private void drawGlyph(Canvas canvas, float cx, float cy, float s, int ink) {
        fillPaint.setColor(ink);
        strokePaint.setColor(ink);
        switch (kind) {
            case KIND_TOMATO:
                drawTomato(canvas, cx, cy, s);
                break;
            case KIND_PEAK:
                drawPeak(canvas, cx, cy, s);
                break;
            case KIND_CLOCK:
                drawClock(canvas, cx, cy, s);
                break;
            case KIND_BARS:
                drawBars(canvas, cx, cy, s);
                break;
            case KIND_GRID:
                drawGrid(canvas, cx, cy, s);
                break;
            case KIND_CHECK:
                drawCheck(canvas, cx, cy, s);
                break;
            case KIND_FOUR:
                drawFour(canvas, cx, cy, s);
                break;
            case KIND_CONVERGE:
                drawConverge(canvas, cx, cy, s);
                break;
            case KIND_YEAR:
                drawYear(canvas, cx, cy, s);
                break;
            case KIND_SUN:
                drawSun(canvas, cx, cy, s);
                break;
            case KIND_SPARKLE:
                drawSparkle(canvas, cx, cy, s);
                break;
            case KIND_DOWNLOAD:
                drawDownload(canvas, cx, cy, s);
                break;
            default:
                drawTomato(canvas, cx, cy, s);
                break;
        }
    }

    /** 累计番茄：果实 + 蒂。 */
    private void drawTomato(Canvas canvas, float cx, float cy, float s) {
        canvas.drawCircle(cx, cy + s * 0.08f, s * 0.6f, fillPaint);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.15f);
        canvas.drawLine(cx, cy - s * 0.5f, cx, cy - s * 0.92f, strokePaint);
        canvas.drawLine(cx, cy - s * 0.68f, cx + s * 0.34f, cy - s * 0.9f, strokePaint);
    }

    /** 单日峰值：两道上行折线。 */
    private void drawPeak(Canvas canvas, float cx, float cy, float s) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.17f);
        path.reset();
        path.moveTo(cx - s * 0.72f, cy + s * 0.2f);
        path.lineTo(cx, cy - s * 0.48f);
        path.lineTo(cx + s * 0.72f, cy + s * 0.2f);
        canvas.drawPath(path, strokePaint);
        path.reset();
        path.moveTo(cx - s * 0.72f, cy + s * 0.86f);
        path.lineTo(cx, cy + s * 0.18f);
        path.lineTo(cx + s * 0.72f, cy + s * 0.86f);
        canvas.drawPath(path, strokePaint);
    }

    /** 累计分钟：表盘 + 指针。 */
    private void drawClock(Canvas canvas, float cx, float cy, float s) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.15f);
        canvas.drawCircle(cx, cy, s * 0.76f, strokePaint);
        canvas.drawLine(cx, cy, cx, cy - s * 0.48f, strokePaint);
        canvas.drawLine(cx, cy, cx + s * 0.4f, cy + s * 0.22f, strokePaint);
    }

    /** 连续有产出：三根递增柱。 */
    private void drawBars(Canvas canvas, float cx, float cy, float s) {
        float bw = s * 0.24f;
        float bottom = cy + s * 0.8f;
        for (int i = 0; i < 3; i++) {
            float h = s * (0.5f + i * 0.42f);
            float x = cx - s * 0.72f + i * s * 0.6f;
            rect.set(x - bw / 2f, bottom - h, x + bw / 2f, bottom);
            canvas.drawRoundRect(rect, bw / 2f, bw / 2f, fillPaint);
        }
    }

    /** 连续有记录：九宫格点阵（中间留空）。 */
    private void drawGrid(Canvas canvas, float cx, float cy, float s) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                if (row == 1 && col == 1) continue;
                float x = cx - s * 0.6f + col * s * 0.6f;
                float y = cy - s * 0.6f + row * s * 0.6f;
                canvas.drawCircle(x, y, s * 0.17f, fillPaint);
            }
        }
    }

    /** 完成承诺：对勾。 */
    private void drawCheck(Canvas canvas, float cx, float cy, float s) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.2f);
        path.reset();
        path.moveTo(cx - s * 0.7f, cy);
        path.lineTo(cx - s * 0.16f, cy + s * 0.58f);
        path.lineTo(cx + s * 0.74f, cy - s * 0.6f);
        canvas.drawPath(path, strokePaint);
    }

    /** 四阶段回顾：四瓣。 */
    private void drawFour(Canvas canvas, float cx, float cy, float s) {
        float d = s * 0.42f;
        canvas.drawCircle(cx - d, cy - d, d * 0.76f, fillPaint);
        canvas.drawCircle(cx + d, cy - d, d * 0.76f, fillPaint);
        canvas.drawCircle(cx - d, cy + d, d * 0.76f, fillPaint);
        canvas.drawCircle(cx + d, cy + d, d * 0.76f, fillPaint);
    }

    /** 预估收敛：两侧相向的折角。 */
    private void drawConverge(Canvas canvas, float cx, float cy, float s) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.18f);
        path.reset();
        path.moveTo(cx - s * 0.82f, cy - s * 0.55f);
        path.lineTo(cx - s * 0.12f, cy);
        path.lineTo(cx - s * 0.82f, cy + s * 0.55f);
        canvas.drawPath(path, strokePaint);
        path.reset();
        path.moveTo(cx + s * 0.82f, cy - s * 0.55f);
        path.lineTo(cx + s * 0.12f, cy);
        path.lineTo(cx + s * 0.82f, cy + s * 0.55f);
        canvas.drawPath(path, strokePaint);
    }

    /** 单年累计：年轮 + 十二刻度。 */
    private void drawYear(Canvas canvas, float cx, float cy, float s) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.13f);
        canvas.drawCircle(cx, cy, s * 0.56f, strokePaint);
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6d;
            float x1 = cx + (float) (s * 0.74d * Math.cos(a));
            float y1 = cy + (float) (s * 0.74d * Math.sin(a));
            float x2 = cx + (float) (s * 0.94d * Math.cos(a));
            float y2 = cy + (float) (s * 0.94d * Math.sin(a));
            canvas.drawLine(x1, y1, x2, y2, strokePaint);
        }
    }

    /** 单年活跃：日轮 + 光芒。 */
    private void drawSun(Canvas canvas, float cx, float cy, float s) {
        canvas.drawCircle(cx, cy, s * 0.42f, fillPaint);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.13f);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4d;
            float x1 = cx + (float) (s * 0.6d * Math.cos(a));
            float y1 = cy + (float) (s * 0.6d * Math.sin(a));
            float x2 = cx + (float) (s * 0.92d * Math.cos(a));
            float y2 = cy + (float) (s * 0.92d * Math.sin(a));
            canvas.drawLine(x1, y1, x2, y2, strokePaint);
        }
    }

    /** 首次 AI 复盘：四角星。 */
    private void drawSparkle(Canvas canvas, float cx, float cy, float s) {
        path.reset();
        path.moveTo(cx, cy - s * 0.95f);
        path.lineTo(cx + s * 0.28f, cy - s * 0.28f);
        path.lineTo(cx + s * 0.95f, cy);
        path.lineTo(cx + s * 0.28f, cy + s * 0.28f);
        path.lineTo(cx, cy + s * 0.95f);
        path.lineTo(cx - s * 0.28f, cy + s * 0.28f);
        path.lineTo(cx - s * 0.95f, cy);
        path.lineTo(cx - s * 0.28f, cy - s * 0.28f);
        path.close();
        canvas.drawPath(path, fillPaint);
    }

    /** 首次导入：下行箭头 + 托盘。 */
    private void drawDownload(Canvas canvas, float cx, float cy, float s) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.18f);
        canvas.drawLine(cx, cy - s * 0.85f, cx, cy + s * 0.16f, strokePaint);
        path.reset();
        path.moveTo(cx - s * 0.38f, cy - s * 0.22f);
        path.lineTo(cx, cy + s * 0.24f);
        path.lineTo(cx + s * 0.38f, cy - s * 0.22f);
        canvas.drawPath(path, strokePaint);
        path.reset();
        path.moveTo(cx - s * 0.68f, cy + s * 0.5f);
        path.lineTo(cx - s * 0.68f, cy + s * 0.86f);
        path.lineTo(cx + s * 0.68f, cy + s * 0.86f);
        path.lineTo(cx + s * 0.68f, cy + s * 0.5f);
        canvas.drawPath(path, strokePaint);
    }

    /** 未解锁的锁形符号。 */
    private void drawLock(Canvas canvas, float cx, float cy, float s, int ink) {
        fillPaint.setColor(ink);
        rect.set(cx - s * 0.5f, cy - s * 0.08f, cx + s * 0.5f, cy + s * 0.78f);
        canvas.drawRoundRect(rect, s * 0.18f, s * 0.18f, fillPaint);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(s * 0.2f);
        rect.set(cx - s * 0.3f, cy - s * 0.62f, cx + s * 0.3f, cy + s * 0.24f);
        canvas.drawArc(rect, 180f, 180f, false, strokePaint);
    }
}
