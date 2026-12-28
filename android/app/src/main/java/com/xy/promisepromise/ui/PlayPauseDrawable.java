// Lucian UX/UI Prompt #007 Play–pause morph · MIT License · https://lucianlabs.dev/uxui-prompt/#007
package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.animation.TimeInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 首页主按钮上的播放 / 暂停图标（改编 lucian #007 Play–pause morph）。
 *
 * 播放三角拆成两片多边形，按下后两片顶点与暂停双竖条的顶点在 420ms 内逐点插值变形；
 * 缓动沿用原组件公式 e = 1 + 2.2(x-1)^3 + 1.2(x-1)^2（带回弹）。
 * 系统「移除动画」关闭时直接切换形态（SPEC §15.5）。
 */
public class PlayPauseDrawable extends Drawable {

    /** 40x40 视框内的顶点（取自 #007 的 PLAY / PAUSE polygon 坐标）。 */
    private static final float[][][] PLAY = {
            { {13f, 8f}, {22.5f, 13.6f}, {22.5f, 26.4f}, {13f, 32f} },
            { {22.5f, 13.6f}, {32f, 20f}, {32f, 20f}, {22.5f, 26.4f} }
    };
    private static final float[][][] PAUSE = {
            { {11f, 9f}, {17f, 9f}, {17f, 31f}, {11f, 31f} },
            { {23f, 9f}, {29f, 9f}, {29f, 31f}, {23f, 31f} }
    };
    private static final long MORPH_MS = 420L;

    private final Context context;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leftPath = new Path();
    private final Path rightPath = new Path();
    private final TimeInterpolator overshoot = new TimeInterpolator() {
        @Override
        public float getInterpolation(float x) {
            float u = x - 1f;
            return 1f + 2.2f * u * u * u + 1.2f * u * u;
        }
    };

    /** 0 = 播放三角；1 = 暂停双竖条。 */
    private float shape = 0f;
    private boolean playing;
    private ValueAnimator morph;

    public PlayPauseDrawable(Context context) {
        this(context, R.color.on_primary);
    }

    /** 指定图标颜色（colorRes 取 @color token；计时页幽灵主按钮用 ink，默认 on_primary 保持兼容）。 */
    public PlayPauseDrawable(Context context, int colorRes) {
        this.context = context;
        paint.setColor(ContextCompat.getColor(context, colorRes));
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        paint.setStrokeWidth(2.4f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** 切换图标形态；animate 为 true 且系统允许动画时播放变形过渡。 */
    public void setPlaying(boolean playing, boolean animate) {
        this.playing = playing;
        float target = playing ? 1f : 0f;
        cancelMorph();
        if (shape == target) {
            invalidateSelf();
            return;
        }
        if (!animate || !Motion.animationsEnabled(context)) {
            shape = target;
            invalidateSelf();
            return;
        }
        morph = ValueAnimator.ofFloat(shape, target);
        morph.setDuration(MORPH_MS);
        morph.setInterpolator(overshoot);
        morph.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shape = (Float) animation.getAnimatedValue();
                invalidateSelf();
            }
        });
        morph.start();
    }

    public boolean isPlaying() {
        return playing;
    }

    private void cancelMorph() {
        if (morph != null) {
            morph.cancel();
            morph = null;
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        float scale = Math.min(bounds.width(), bounds.height()) / 40f;
        float dx = bounds.left + (bounds.width() - 40f * scale) / 2f;
        float dy = bounds.top + (bounds.height() - 40f * scale) / 2f;
        canvas.save();
        canvas.translate(dx, dy);
        canvas.scale(scale, scale);
        canvas.drawPath(morphPath(leftPath, 0), paint);
        canvas.drawPath(morphPath(rightPath, 1), paint);
        canvas.restore();
    }

    private Path morphPath(Path path, int piece) {
        path.reset();
        for (int j = 0; j < 4; j++) {
            float x = PLAY[piece][j][0] + (PAUSE[piece][j][0] - PLAY[piece][j][0]) * shape;
            float y = PLAY[piece][j][1] + (PAUSE[piece][j][1] - PLAY[piece][j][1]) * shape;
            if (j == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        return path;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
