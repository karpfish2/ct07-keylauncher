package io.github.keylauncher;

import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.util.LruCache;

import java.util.HashSet;

/**
 * Маленький LRU-кеш иконок нужного размера.
 * Режим Material You: глиф рендерится в маску ALPHA_8 (1 байт/пиксель), а цвет задаётся
 * при отрисовке — одна маска годится и для обычного, и для выделенного состояния.
 * Оригинальный режим: ARGB-битмап иконки приложения.
 * Загрузка — в фоновом потоке, доступ к кешу — только из главного.
 */
final class IconCache {
    private final PackageManager pm;
    private final Resources res;
    private final Handler worker, main;
    private final LruCache<String, Bitmap> cache = new LruCache<>(40);
    private final HashSet<String> pending = new HashSet<>();
    private int size;
    private int style = Prefs.ICONS_THEMED;
    private int shape = IconShape.CIRCLE;
    private int generation;
    Runnable onLoaded;

    IconCache(PackageManager pm, Resources res, Handler worker, Handler main) {
        this.pm = pm;
        this.res = res;
        this.worker = worker;
        this.main = main;
    }

    void configure(int s, int style, int shape) {
        if (s != size || style != this.style || shape != this.shape) {
            size = s;
            this.style = style;
            this.shape = shape;
            clear();
        }
    }

    void clear() {
        cache.evictAll();
        pending.clear();
        generation++;
    }

    /** null — ещё грузится (или у приложения нет глифа в режиме Material You). */
    Bitmap get(AppRepository.App a) {
        Bitmap b = cache.get(a.key);
        if (b == null) request(a);
        return b;
    }

    void request(final AppRepository.App a) {
        if (size <= 0 || (style == Prefs.ICONS_THEMED && a.glyph == 0)) return;
        if (pending.contains(a.key) || cache.get(a.key) != null) return;
        pending.add(a.key);
        final int s = size, gen = generation;
        final int glyph = style == Prefs.ICONS_THEMED ? a.glyph : 0;
        final boolean mask = style == Prefs.ICONS_ORIGINAL;
        final int iconShape = shape;
        final ComponentName cn = a.cn;
        worker.post(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = glyph != 0 ? renderGlyph(glyph, s) : renderIcon(cn, s, mask, iconShape);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation) return;
                        pending.remove(a.key);
                        cache.put(a.key, b);
                        if (onLoaded != null) onLoaded.run();
                    }
                });
            }
        });
    }

    private Bitmap renderIcon(ComponentName cn, int s, boolean mask, int shape) {
        Drawable d;
        try {
            d = pm.getActivityIcon(cn);
        } catch (Exception e) {
            d = pm.getDefaultActivityIcon();
        }
        Bitmap b = draw(d, s);
        if (!mask) return b;
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        IconShape.draw(c, 0, 0, s, s, shape, p);
        p.setXfermode(null);
        return b;
    }

    private Bitmap renderGlyph(int id, int s) {
        Bitmap argb = draw(res.getDrawable(id, null), s);
        Bitmap mask = argb.extractAlpha();
        argb.recycle();
        return mask;
    }

    private static Bitmap draw(Drawable d, int s) {
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, s, s);
        d.draw(c);
        return b;
    }
}
