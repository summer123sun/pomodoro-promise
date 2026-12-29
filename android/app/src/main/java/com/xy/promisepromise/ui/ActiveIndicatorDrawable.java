package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 底栏选中态指示器（自绘）：一枚珊瑚色圆角方块同时包住选中项的图标与文字，
 * 使「图标 + 文字」读作一个整体，而不是图标背后一小块、标签落在方块之外。
 *
 * 方块位置由图标视图与标签视图的实际布局推出，每次绘制重算，
 * 因此选中态上浮、图标待机动效与窗口尺寸变化都能同步。
 * 配色只用 Android 专属 token nav_indicator（淡珊瑚低 α）。
 */
public class ActiveIndicatorDrawable extends Drawable {

    /** 方块圆角（dp）：圆角方块轮廓，不是胶囊。 */
    private static final float RADIUS_DP = 14f;
    /** 方块左右留白（dp）：比图标与文字各宽一圈，形成整体外廓。 */
    private static final float PADDING_X_DP = 12f;
    /** 方块上下留白（dp）。 */
    private static final float PADDING_Y_DP = 6f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int[] iconOffset = new int[2];
    private final int[] labelOffset = new int[2];

    private final float radiusPx;
    private final float paddingXPx;
    private final float paddingYPx;

    private View itemView;
    private View iconView;
    private boolean selected;

    public ActiveIndicatorDrawable(Context context) {
        paint.setColor(ContextCompat.getColor(context, R.color.nav_indicator));
        float density = context.getResources().getDisplayMetrics().density;
        radiusPx = RADIUS_DP * density;
        paddingXPx = PADDING_X_DP * density;
        paddingYPx = PADDING_Y_DP * density;
    }

    /** 绑定导航项与图标视图（标签视图每次绘制时按可见性查找）。 */
    public void bind(View item, View icon) {
        itemView = item;
        iconView = icon;
        invalidateSelf();
    }

    /** 选中态开关：只有选中项画方块。 */
    public void setSelected(boolean value) {
        if (selected == value) return;
        selected = value;
        invalidateSelf();
    }

    /** 布局变化后重绘（图标与标签位置变化时需要重算方块）。 */
    public void refresh() {
        invalidateSelf();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!selected) return;
        View item = itemView;
        View icon = iconView;
        if (item == null || icon == null) return;
        View label = findVisibleLabel(item);
        if (label == null) return;
        if (icon.getWidth() <= 0 || label.getWidth() <= 0) return;
        if (!offsetIn(item, icon, iconOffset) || !offsetIn(item, label, labelOffset)) return;
        float left = Math.min(iconOffset[0], labelOffset[0]);
        float top = Math.min(iconOffset[1], labelOffset[1]);
        float right = Math.max(iconOffset[0] + icon.getWidth(), labelOffset[0] + label.getWidth());
        float bottom = Math.max(iconOffset[1] + icon.getHeight(), labelOffset[1] + label.getHeight());
        rect.set(left - paddingXPx, top - paddingYPx, right + paddingXPx, bottom + paddingYPx);
        Rect bounds = getBounds();
        if (bounds.width() > 0 && bounds.height() > 0) {
            rect.left = Math.max(rect.left, 0f);
            rect.top = Math.max(rect.top, 0f);
            rect.right = Math.min(rect.right, bounds.width());
            rect.bottom = Math.min(rect.bottom, bounds.height());
        }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint);
    }

    /**
     * 找导航项内当前可见的标签（Material 的 labeled 模式按选中态在
     * smallLabel 与 largeLabel 之间切换，取可见且有文字的那个）。
     */
    @androidx.annotation.Nullable
    private static View findVisibleLabel(View item) {
        View found = null;
        if (item instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) item;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView) {
                    TextView text = (TextView) child;
                    if (text.getVisibility() == View.VISIBLE && text.getText().length() > 0) {
                        if (found == null || text.getTextSize() > ((TextView) found).getTextSize()) {
                            found = text;
                        }
                        continue;
                    }
                }
                View nested = findVisibleLabel(child);
                if (nested instanceof TextView) {
                    TextView nestedText = (TextView) nested;
                    if (found == null || nestedText.getTextSize() > ((TextView) found).getTextSize()) {
                        found = nestedText;
                    }
                }
            }
        }
        return found;
    }

    /** 取子视图相对祖先视图的左上角偏移（含各级 translation）。 */
    private static boolean offsetIn(View ancestor, View child, int[] out) {
        int x = 0;
        int y = 0;
        View current = child;
        while (current != null && current != ancestor) {
            x += current.getLeft() + Math.round(current.getTranslationX());
            y += current.getTop() + Math.round(current.getTranslationY());
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        if (current != ancestor) return false;
        out[0] = x;
        out[1] = y;
        return true;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
