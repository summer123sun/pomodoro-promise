package com.xy.promisepromise.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 程序生成的水波焦散纹理 Drawable（PLAN-11 §1 / §3 / E1）。
 * 构造时生成一张 256×256 的低透明度正弦脊线网络 Bitmap 并缓存（只生成一次）；
 * 绘制时按 bounds 以 128dp 平铺（REPEAT）缩放铺满。颜色取自 R.color.glass_glow_cool 的 RGB，
 * 透明度由强度计算，无硬编码 hex。
 */
public class WaterCausticDrawable extends Drawable {

    private static final int TEXTURE_SIZE = 256;
    private static final float TILE_DP = 128f;

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final BitmapShader shader;
    private final Matrix matrix = new Matrix();
    private int alpha = 255;

    public WaterCausticDrawable(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        int baseColor = ContextCompat.getColor(context, R.color.glass_glow_cool);
        Bitmap texture = buildTexture(baseColor);
        shader = new BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        paint.setShader(shader);
    }

    private static Bitmap buildTexture(int baseColor) {
        int size = TEXTURE_SIZE;
        int[] pixels = new int[size * size];
        int red = Color.red(baseColor);
        int green = Color.green(baseColor);
        int blue = Color.blue(baseColor);
        double twoPi = Math.PI * 2.0;
        for (int y = 0; y < size; y++) {
            double v = twoPi * y / size;
            double sv = Math.sin(v * 2.0);
            double tv = Math.sin(v * 3.0);
            for (int x = 0; x < size; x++) {
                double u = twoPi * x / size;
                double su = Math.sin(u * 2.0);
                double tu = Math.sin(u * 3.0);
                double f1 = Math.sin(u * 2.0 + sv * sv * 1.6);
                double f2 = Math.sin(v * 3.0 + tu * tu * 1.4);
                double f3 = Math.sin((u + v) * 2.0 + 1.2);
                double ridge = Math.abs(f1 + f2 * 0.8 + f3 * 0.4);
                double line = 1.0 - Math.min(1.0, ridge * 0.55);
                double intensity = line * line * line * line;
                double soft = 0.35 + 0.65 * (0.5 + 0.5 * su * sv);
                int a = (int) Math.round(Math.max(0.0, Math.min(1.0, intensity * soft)) * 150.0);
                pixels[y * size + x] = Color.argb(a, red, green, blue);
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size);
        return bitmap;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        float tile = TILE_DP * density;
        float scale = tile / TEXTURE_SIZE;
        matrix.setScale(scale, scale);
        shader.setLocalMatrix(matrix);
        paint.setAlpha(alpha);
        canvas.drawRect(bounds, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = Math.max(0, Math.min(255, alpha));
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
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
