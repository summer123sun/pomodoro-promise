package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 底栏细分隔线（自绘）：四个导航项之间各一道细竖线。
 *
 * 位置：与 BottomNavigationView 同宽（布局上用同样的左右 margin 挂载），
 * 三道线落在四个 item 的边界处（可用宽度的 1/4、2/4、3/4）。
 *
 * 视觉：1dp 细实线，颜色取 @color/ink 配低 alpha（明暗自适应，不硬编码色值），
 * 浅色玻璃底上清晰但不抢眼。
 *
 * 高度：从图标区延伸到文字区（约占底栏内容高度的六成），
 * 不贯穿整个底栏高度，保留参考图那种「线只走到文字区」的克制感。
 *
 * 交互：不接收触摸（clickable=false / focusable=false / 无障碍隐藏），
 * 且不拦截导航项的点击区域——分隔线层只画线，不参与命中测试。
 */
public class NavDividerView extends View {

    /** 分隔线数量：四个 Tab 之间三道。 */
    private static final int DIVIDER_COUNT = 3;

    /** 线宽（dp）：1dp 细实线。 */
    private static final float STROKE_WIDTH_DP = 1f;

    /** 线色 alpha：@color/ink 低透明度，浅底可辨但不抢眼。 */
    private static final int STROKE_ALPHA = 40;

    /** 竖直方向占底栏高度的比例（顶部、底部）：线从图标区延伸到文字区。 */
    private static final float TOP_RATIO = 0.20f;
    private static final float BOTTOM_RATIO = 0.80f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public NavDividerView(Context context) {
        this(context, null);
    }

    public NavDividerView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = context.getResources().getDisplayMetrics().density;
        int ink = ContextCompat.getColor(context, R.color.ink);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(STROKE_WIDTH_DP * density);
        paint.setColor(ink);
        paint.setAlpha(STROKE_ALPHA);
        paint.setStrokeCap(Paint.Cap.BUTT);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float top = h * TOP_RATIO;
        float bottom = h * BOTTOM_RATIO;
        // 三道线分别对齐四个 item 的边界
        for (int i = 1; i <= DIVIDER_COUNT; i++) {
            float x = w * i / (float) (DIVIDER_COUNT + 1);
            canvas.drawLine(x, top, x, bottom, paint);
        }
    }
}
