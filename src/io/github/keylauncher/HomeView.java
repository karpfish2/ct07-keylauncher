package io.github.keylauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import io.github.keylauncher.AppRepository.App;

/**
 * Весь главный экран — один View, рисующий на Canvas: шапка, сетка 3×3, точки страниц,
 * бар софт-клавиш и меню. Никаких вложенных View — минимум памяти и работы на layout.
 */
final class HomeView extends View {
    static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3;

    int cols = 2, rows = 2, perPage = 4;
    int iconStyle = Prefs.ICONS_THEMED;
    int iconShape = IconShape.CIRCLE;

    private final float d, baseSp;
    private float sp;
    float fontScale = 1f;
    private final IconCache icons;

    ThemeColors t;
    List<App> apps = new ArrayList<>();
    int focus;
    boolean loaded, moving, digitHints, wallpaper;
    MenuOverlay menu;
    String time = "", date = "";
    /** Короткое сообщение-«снекбар» над баром софт-клавиш (null — нет). */
    private String snack;
    private final Runnable hideSnack = new Runnable() {
        @Override
        public void run() {
            snack = null;
            invalidate();
        }
    };
    int battery = -1;
    boolean charging;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final RectF r = new RectF();
    private final Path bolt = new Path();
    private final Path iconPath = new Path();

    private float headerH, softH, dotsH, cellW, cellH, circleR;
    private int iconPx, labelW;

    HomeView(Context c, IconCache icons) {
        super(c);
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        d = dm.density;
        baseSp = dm.scaledDensity;
        sp = baseSp;
        this.icons = icons;
        stroke.setStyle(Paint.Style.STROKE);
        label.setTextSize(12 * sp);
    }

    // ---------------- модель ----------------

    int pageCount() {
        return Math.max(1, (apps.size() + perPage - 1) / perPage);
    }

    int page() {
        return focus / perPage;
    }

    void setFontScale(float s) {
        if (s == fontScale) return;
        fontScale = s;
        sp = baseSp * s;
        relayout();
        invalidate();
    }

    void setGrid(int c, int r, int style, int shape) {
        if (c == cols && r == rows && style == iconStyle && shape == iconShape) return;
        cols = c;
        rows = r;
        perPage = c * r;
        iconStyle = style;
        iconShape = shape;
        relayout();
        invalidate();
    }

    App focused() {
        return focus >= 0 && focus < apps.size() ? apps.get(focus) : null;
    }

    void clampFocus() {
        if (focus >= apps.size()) focus = apps.size() - 1;
        if (focus < 0) focus = 0;
    }

    /** Куда уходит фокус из ячейки g по направлению dir (с переходом между страницами). */
    int target(int g, int dir) {
        int n = apps.size();
        if (n == 0) return 0;
        int pp = perPage, pages = pageCount(), page = g / pp, pos = g % pp;
        int row = pos / cols, col = pos % cols;
        int t;
        switch (dir) {
            case RIGHT:
                if (col < cols - 1 && g + 1 < n) return g + 1;
                t = ((page + 1) % pages) * pp + row * cols;
                return Math.min(t, n - 1);
            case LEFT:
                if (col > 0) return g - 1;
                t = ((page - 1 + pages) % pages) * pp + row * cols + cols - 1;
                return Math.min(t, n - 1);
            case DOWN:
                if (row < rows - 1 && g + cols < n) return g + cols;
                if (row < rows - 1 && page * pp + (row + 1) * cols < n) return n - 1;
                t = ((page + 1) % pages) * pp + col;
                return Math.min(t, n - 1);
            case UP:
            default:
                if (row > 0) return g - cols;
                int p = (page - 1 + pages) % pages;
                t = p * pp + (rows - 1) * cols + col;
                while (t >= n && t - cols >= p * pp) t -= cols;
                return Math.min(t, n - 1);
        }
    }

    void navigate(int dir) {
        if (apps.isEmpty()) return;
        int to = target(focus, dir);
        if (moving && to != focus) {
            App a = apps.remove(focus);
            apps.add(to, a);
        }
        focus = to;
        invalidate();
    }

    void flipPage(int delta) {
        if (apps.isEmpty()) return;
        int pages = pageCount();
        int p = (page() + delta + pages) % pages;
        focus = Math.min(p * perPage + focus % perPage, apps.size() - 1);
        invalidate();
    }

    void resetLayouts() {
        for (App a : apps) a.layout = null;
    }

    // ---------------- геометрия ----------------

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        relayout();
    }

    private void relayout() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        boolean big = cols <= 2;
        float fs = Math.max(1f, fontScale);
        headerH = 52 * d * fs;
        softH = 30 * d * fs;
        dotsH = 14 * d;
        cellW = w / (float) cols;
        cellH = (h - headerH - softH - dotsH) / rows;
        label.setTextSize((big ? 17 : 13) * sp);
        float labelH = (big ? 50 : 38) * d * fontScale;
        circleR = Math.max(12 * d, Math.min((big ? 40 : 26) * d, (cellH - labelH - 10 * d) / 2f));
        // Глиф Material You меньше подложки; в режиме Android фона нет вовсе.
        float iconRatio = iconStyle == Prefs.ICONS_THEMED ? 0.56f
                : iconStyle == Prefs.ICONS_ANDROID ? 0.96f : 0.78f;
        iconPx = Math.round(circleR * 2 * iconRatio);
        labelW = (int) (cellW - 10 * d);
        icons.configure(iconPx, iconStyle, iconShape);
        resetLayouts();
    }

    private StaticLayout layoutFor(App a) {
        if (a.layout == null || a.layoutW != labelW) {
            a.layout = StaticLayout.Builder.obtain(a.label, 0, a.label.length(), label, labelW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setIncludePad(false)
                    .build();
            a.layoutW = labelW;
        }
        return a.layout;
    }

    private float centerBaseline(float cy, Paint p) {
        return cy - (p.ascent() + p.descent()) / 2f;
    }

    // ---------------- отрисовка ----------------

    @Override
    protected void onDraw(Canvas c) {
        if (t == null) return;
        int w = getWidth(), h = getHeight();
        if (wallpaper) {
            c.drawColor(ThemeColors.withAlpha(t.surface, 0x8C), PorterDuff.Mode.SRC);
        } else {
            c.drawColor(t.surface);
        }
        drawHeader(c, w);
        drawGrid(c, w, h);
        drawDots(c, w, h);
        if (snack != null && menu == null) drawSnack(c, w, h);
        if (menu != null) drawMenu(c, w, h);
        drawSoftBar(c, w, h);
    }

    private void drawHeader(Canvas c, int w) {
        float pad = 12 * d;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(light);
        text.setTextSize(40 * sp);
        text.setColor(t.onSurface);
        c.drawText(time, pad, centerBaseline(headerH / 2f, text), text);

        // батарея
        float bw = 20 * d, bh = 10 * d;
        float bx = w - pad - bw - 2 * d, by = headerH * 0.34f - bh / 2f;
        if (battery >= 0) {
            stroke.setColor(t.onSurfaceVariant);
            stroke.setStrokeWidth(1.2f * d);
            r.set(bx, by, bx + bw, by + bh);
            c.drawRoundRect(r, 2.5f * d, 2.5f * d, stroke);
            fill.setColor(t.onSurfaceVariant);
            r.set(bx + bw + 0.6f * d, by + bh * 0.3f, bx + bw + 2.4f * d, by + bh * 0.7f);
            c.drawRect(r, fill);
            boolean low = battery <= 15 && !charging;
            fill.setColor(low ? t.error : charging ? t.primary : t.onSurfaceVariant);
            float lvl = Math.max(0.08f, battery / 100f);
            r.set(bx + 2.2f * d, by + 2.2f * d, bx + 2.2f * d + (bw - 4.4f * d) * lvl, by + bh - 2.2f * d);
            c.drawRoundRect(r, 1 * d, 1 * d, fill);
            if (charging) {
                float cx = bx + bw / 2f, cy = by + bh / 2f, s = bh * 0.42f;
                bolt.rewind();
                bolt.moveTo(cx + s * 0.25f, cy - s);
                bolt.lineTo(cx - s * 0.6f, cy + s * 0.15f);
                bolt.lineTo(cx - s * 0.05f, cy + s * 0.15f);
                bolt.lineTo(cx - s * 0.25f, cy + s);
                bolt.lineTo(cx + s * 0.6f, cy - s * 0.15f);
                bolt.lineTo(cx + s * 0.05f, cy - s * 0.15f);
                bolt.close();
                fill.setColor(t.surface);
                c.drawPath(bolt, fill);
            }
            text.setTypeface(medium);
            text.setTextSize(13 * sp);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(t.onSurfaceVariant);
            c.drawText(battery + "%", bx - 5 * d, centerBaseline(by + bh / 2f, text), text);
        }

        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(14 * sp);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(t.onSurfaceVariant);
        c.drawText(date, w - pad, centerBaseline(headerH * 0.70f, text), text);
    }

    private void drawGrid(Canvas c, int w, int h) {
        int n = apps.size();
        if (n == 0) {
            text.setTypeface(Typeface.DEFAULT);
            text.setTextSize(16 * sp);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(t.onSurfaceVariant);
            c.drawText(loaded ? "Нет приложений" : "Загрузка…", w / 2f,
                    centerBaseline(headerH + cellH * rows / 2f, text), text);
            return;
        }
        int page = page();
        boolean big = cols <= 2;
        float radius = (big ? 26 : 18) * d;
        for (int i = 0; i < perPage; i++) {
            int g = page * perPage + i;
            if (g >= n) break;
            App a = apps.get(g);
            float x = (i % cols) * cellW, y = headerH + (i / cols) * cellH;
            boolean f = g == focus && menu == null;
            float labelBlock = layoutFor(a).getHeight() + 4 * d;
            // Круг + подпись центрируются в ячейке по вертикали.
            float top = y + Math.max(5 * d, (cellH - circleR * 2 - labelBlock) / 2f);
            float cx = x + cellW / 2f, cy = top + circleR;

            if (f) {
                r.set(x + 4 * d, y + 2 * d, x + cellW - 4 * d, y + cellH - 2 * d);
                fill.setColor(moving ? t.primaryContainer : t.secondaryContainer);
                c.drawRoundRect(r, radius, radius, fill);
                if (moving) {
                    stroke.setColor(t.primary);
                    stroke.setStrokeWidth(2 * d);
                    c.drawRoundRect(r, radius, radius, stroke);
                }
            }

            int glyphColor = 0xFF000000;
            if (iconStyle != Prefs.ICONS_ANDROID) {
                if (iconStyle == Prefs.ICONS_THEMED) {
                    // Themed icons: тональная подложка + однотонный глиф; в фокусе — инверсия.
                    fill.setColor(f ? t.primary : t.primaryContainer);
                    glyphColor = f ? t.onPrimary : t.onPrimaryContainer;
                } else {
                    fill.setColor(f ? t.surface : t.surfaceContainerHigh);
                }
                if (wallpaper && !f) fill.setColor(ThemeColors.withAlpha(fill.getColor(), 0xD8));
                IconShape.draw(c, cx - circleR, cy - circleR, cx + circleR, cy + circleR,
                        iconShape, fill, iconPath);
            }

            Bitmap b = icons.get(a);
            if (b != null) {
                bmp.setColor(glyphColor);
                c.drawBitmap(b, cx - b.getWidth() / 2f, cy - b.getHeight() / 2f, bmp);
            } else if (iconStyle == Prefs.ICONS_THEMED && a.glyph == 0) {
                text.setTypeface(medium);
                text.setTextSize(circleR * 0.95f);
                text.setTextAlign(Paint.Align.CENTER);
                text.setColor(glyphColor);
                c.drawText(a.letter, cx, centerBaseline(cy, text), text);
            }

            if (digitHints && menu == null && !moving) {
                text.setTypeface(medium);
                text.setTextSize((big ? 13 : 11) * sp);
                text.setTextAlign(Paint.Align.LEFT);
                text.setColor(f ? t.onSecondaryContainer : t.outline);
                c.drawText(String.valueOf(i + 1), x + (big ? 12 : 9) * d, y + (big ? 20 : 15) * d, text);
            }

            label.setColor(f ? t.onSecondaryContainer : t.onSurface);
            c.save();
            c.translate(x + (cellW - labelW) / 2f, cy + circleR + 4 * d);
            layoutFor(a).draw(c);
            c.restore();
        }
        // Подгружаем следующую страницу заранее, чтобы листание было мгновенным.
        int next = ((page + 1) % pageCount()) * perPage;
        for (int g = next; g < Math.min(next + perPage, n); g++) icons.request(apps.get(g));
    }

    private void drawDots(Canvas c, int w, int h) {
        int pages = pageCount();
        if (pages <= 1) return;
        float cy = h - softH - dotsH / 2f;
        int page = page();
        if (pages > 12) {
            text.setTypeface(medium);
            text.setTextSize(12 * sp);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(t.onSurfaceVariant);
            c.drawText((page + 1) + " / " + pages, w / 2f, centerBaseline(cy, text), text);
            return;
        }
        float dot = 6 * d, gap = 5 * d, act = 16 * d;
        float total = act + (pages - 1) * (dot + gap);
        float x = (w - total) / 2f;
        for (int p = 0; p < pages; p++) {
            if (p == page) {
                fill.setColor(t.primary);
                r.set(x, cy - dot / 2f, x + act, cy + dot / 2f);
                c.drawRoundRect(r, dot / 2f, dot / 2f, fill);
                x += act + gap;
            } else {
                fill.setColor(t.outlineVariant);
                c.drawCircle(x + dot / 2f, cy, dot / 2f, fill);
                x += dot + gap;
            }
        }
    }

    void showSnack(String msg, long durationMs) {
        snack = msg;
        removeCallbacks(hideSnack);
        if (durationMs > 0) postDelayed(hideSnack, durationMs);
        invalidate();
    }

    /** Снекбар M3: тёмная (inverse) плашка над нижним баром. */
    private void drawSnack(Canvas c, int w, int h) {
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(14 * sp);
        text.setTextAlign(Paint.Align.LEFT);
        float pad = 8 * d, hgt = Math.max(36 * d, -text.ascent() + text.descent() + 18 * d);
        float bottom = h - softH - 6 * d;
        r.set(pad, bottom - hgt, w - pad, bottom);
        fill.setColor(t.dark ? t.onSurface : ThemeColors.withAlpha(t.onSurface, 0xF2));
        c.drawRoundRect(r, 8 * d, 8 * d, fill);
        text.setColor(t.surface);
        CharSequence m = TextUtils.ellipsize(snack, text, r.width() - 24 * d, TextUtils.TruncateAt.END);
        c.drawText(m, 0, m.length(), r.left + 12 * d, centerBaseline(r.centerY(), text), text);
    }

    private void drawSoftBar(Canvas c, int w, int h) {
        String left, center, right;
        if (menu != null) {
            left = "";
            center = menu.selected() != null ? "Выбрать" : "";
            right = menu.parent != null ? "Назад" : "Закрыть";
        } else if (moving) {
            left = "Готово";
            center = "Положить";
            right = "Отмена";
        } else {
            left = "Опции";
            center = apps.isEmpty() ? "" : "Открыть";
            right = "Очистить";
        }
        float top = h - softH;
        if (menu == null) {
            fill.setColor(wallpaper ? ThemeColors.withAlpha(t.surfaceContainer, 0xD8) : t.surfaceContainer);
            c.drawRect(0, top, w, h, fill);
        }
        float base;
        text.setTextSize(15 * sp);
        text.setTypeface(medium);
        base = centerBaseline(top + softH / 2f, text);
        float pad = 10 * d;
        text.setColor(t.onSurface);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(left, pad, base, text);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(right, w - pad, base, text);
        if (!center.isEmpty()) {
            text.setTextAlign(Paint.Align.CENTER);
            float cw = text.measureText(center) + 20 * d;
            fill.setColor(t.primary);
            r.set(w / 2f - cw / 2f, top + 4 * d, w / 2f + cw / 2f, h - 4 * d);
            c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
            text.setColor(t.onPrimary);
            c.drawText(center, w / 2f, base, text);
        }
    }

    private void drawMenu(Canvas c, int w, int h) {
        fill.setColor(t.scrim);
        c.drawRect(0, 0, w, h, fill);

        float itemH = 42 * d * fontScale, titleH = 40 * d * fontScale;
        float avail = h - softH - 36 * d - titleH - 6 * d;
        int visible = Math.max(1, Math.min(menu.items.size(), (int) (avail / itemH)));
        menu.visible = visible;
        menu.ensureVisible();
        float sheetTop = h - softH - 6 * d - visible * itemH - titleH;

        fill.setColor(t.surfaceContainer);
        r.set(0, sheetTop, w, h + 28 * d);
        c.drawRoundRect(r, 24 * d, 24 * d, fill);
        fill.setColor(t.outlineVariant);
        r.set(w / 2f - 16 * d, sheetTop + 7 * d, w / 2f + 16 * d, sheetTop + 11 * d);
        c.drawRoundRect(r, 2 * d, 2 * d, fill);

        text.setTypeface(medium);
        text.setTextSize(14 * sp);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(t.onSurfaceVariant);
        CharSequence title = TextUtils.ellipsize(menu.title, text, w - 40 * d, TextUtils.TruncateAt.END);
        c.drawText(title, 0, title.length(), 20 * d, centerBaseline(sheetTop + 25 * d, text), text);

        for (int i = 0; i < visible; i++) {
            int idx = menu.top + i;
            MenuOverlay.Item it = menu.items.get(idx);
            float y = sheetTop + titleH + i * itemH;
            boolean sel = idx == menu.sel && it.enabled;
            if (sel) {
                fill.setColor(t.secondaryContainer);
                r.set(8 * d, y + 2 * d, w - 8 * d, y + itemH - 2 * d);
                c.drawRoundRect(r, (itemH - 4 * d) / 2f, (itemH - 4 * d) / 2f, fill);
            }
            float x = 20 * d, cy = y + itemH / 2f;
            if (it.swatch != 0) {
                fill.setColor(it.swatch);
                c.drawCircle(x + 8 * d, cy, 8 * d, fill);
                if (it.checked) {
                    stroke.setColor(sel ? t.onSecondaryContainer : t.onSurface);
                    stroke.setStrokeWidth(2 * d);
                    c.drawCircle(x + 8 * d, cy, 11 * d, stroke);
                }
                x += 28 * d;
            }
            float right = w - 20 * d;
            if (it.value != null) {
                text.setTypeface(Typeface.DEFAULT);
                text.setTextSize(14 * sp);
                text.setTextAlign(Paint.Align.RIGHT);
                text.setColor(sel ? t.onSecondaryContainer : t.primary);
                c.drawText(it.value, right, centerBaseline(cy, text), text);
                right -= text.measureText(it.value) + 10 * d;
            }
            text.setTypeface(sel ? medium : Typeface.DEFAULT);
            text.setTextSize(16 * sp);
            text.setTextAlign(Paint.Align.LEFT);
            int col = sel ? t.onSecondaryContainer : t.onSurface;
            text.setColor(it.enabled ? col : ThemeColors.withAlpha(t.onSurface, 0x61));
            CharSequence lbl = TextUtils.ellipsize(it.label, text, Math.max(0, right - x), TextUtils.TruncateAt.END);
            c.drawText(lbl, 0, lbl.length(), x, centerBaseline(cy, text), text);
        }

        if (menu.items.size() > visible) {
            float trackTop = sheetTop + titleH, trackH = visible * itemH;
            float thumbH = trackH * visible / menu.items.size();
            float thumbY = trackTop + (trackH - thumbH) * menu.top / (menu.items.size() - visible);
            fill.setColor(t.outline);
            r.set(w - 4 * d, thumbY, w - 2 * d, thumbY + thumbH);
            c.drawRoundRect(r, d, d, fill);
        }
    }
}
