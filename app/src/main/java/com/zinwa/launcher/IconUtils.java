package com.zinwa.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

public final class IconUtils {
    private IconUtils() { }

    public static Drawable application(Context context, String label, String packageName, Drawable source) {
        return new SquircleDrawable(context, label, source, null, false);
    }

    public static Drawable applicationModern(Context context, String label, String packageName, Drawable source) {
        return new SquircleDrawable(context, label, source, null, true);
    }

    public static Drawable folder(Context context, String label, Bitmap[] members) {
        return new SquircleDrawable(context, label, null, members, false);
    }

    public static Drawable initial(Context context, String label) {
        return new SquircleDrawable(context, label, null, null, false);
    }

    private static final class SquircleDrawable extends Drawable {
        private final String label;
        private final Drawable source;
        private final Bitmap[] members;
        private final boolean modernSource;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        SquircleDrawable(Context context, String label, Drawable source, Bitmap[] members,
                         boolean modernSource) {
            this.label = label == null ? "" : label;
            this.source = source;
            this.members = members;
            this.modernSource = modernSource;
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.width() <= 0 || bounds.height() <= 0) return;
            RectF square = new RectF(bounds);
            float radius = Math.min(square.width(), square.height()) * .25f;
            Path mask = new Path();
            mask.addRoundRect(square, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(mask);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            canvas.drawRect(square, paint);
            if (members != null) drawFolder(canvas, square);
            else if (source != null) drawSource(canvas, square);
            else drawFallback(canvas, square);
            canvas.restore();
        }

        private void drawSource(Canvas canvas, RectF b) {
            Rect previous = source.getBounds();
            float inset = modernSource ? 0f : b.width() * .15f;
            source.setBounds((int)(b.left + inset), (int)(b.top + inset),
                    (int)(b.right - inset), (int)(b.bottom - inset));
            source.draw(canvas);
            source.setBounds(previous);
        }

        private void drawFolder(Canvas canvas, RectF b) {
            float pad = b.width() * .11f;
            float gap = b.width() * .035f;
            float cell = (b.width() - 2 * pad - gap) / 2f;
            for (int i = 0; i < members.length && i < 4; i++) {
                if (members[i] == null) continue;
                float x = b.left + pad + (i % 2) * (cell + gap);
                float y = b.top + pad + (i / 2) * (cell + gap);
                canvas.drawBitmap(members[i], null, new RectF(x, y, x + cell, y + cell), paint);
            }
        }

        private void drawFallback(Canvas canvas, RectF b) {
            int[] colors = {0xFF4285F4, 0xFF9B72CB, 0xFF34A853, 0xFFF472B6, 0xFFFB923C};
            int color = colors[(label.hashCode() & 0x7fffffff) % colors.length];
            paint.setShader(new android.graphics.LinearGradient(b.left, b.top, b.right, b.bottom,
                    color, 0xFF9B72CB, android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(b, paint);
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(b.width() * .48f);
            String initial = label.length() == 0 ? "?" : label.substring(0, 1).toUpperCase();
            canvas.drawText(initial, b.centerX(),
                    b.centerY() - (paint.ascent() + paint.descent()) / 2, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
