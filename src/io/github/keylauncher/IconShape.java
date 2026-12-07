package io.github.keylauncher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Формы подложки и маски значков приложений. */
final class IconShape {
    static final int CIRCLE = 0, ROUNDED = 1, SQUARE = 2, TEARDROP = 3;

    private IconShape() {
    }

    static void draw(Canvas c, float left, float top, float right, float bottom,
                     int shape, Paint paint) {
        draw(c, left, top, right, bottom, shape, paint, new Path());
    }

    static void draw(Canvas c, float left, float top, float right, float bottom,
                     int shape, Paint paint, Path reusable) {
        if (shape == CIRCLE) {
            c.drawCircle((left + right) / 2f, (top + bottom) / 2f,
                    Math.min(right - left, bottom - top) / 2f, paint);
            return;
        }
        float w = right - left, h = bottom - top;
        if (shape == SQUARE) {
            c.drawRect(left, top, right, bottom, paint);
            return;
        }
        reusable.rewind();
        if (shape == TEARDROP) {
            float r = Math.min(w, h) * 0.50f;
            float small = Math.min(w, h) * 0.12f;
            reusable.addRoundRect(left, top, right, bottom, new float[]{
                    r, r, r, r, r, r, small, small
            }, Path.Direction.CW);
        } else {
            float r = Math.min(w, h) * 0.28f;
            reusable.addRoundRect(left, top, right, bottom, r, r, Path.Direction.CW);
        }
        c.drawPath(reusable, paint);
    }
}
