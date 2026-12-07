package io.github.keylauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class Prefs {
    static final int ICONS_THEMED = 0, ICONS_ORIGINAL = 1, ICONS_ANDROID = 2;

    private final SharedPreferences sp;
    private final int defSeed;

    Prefs(Context c) {
        sp = c.getSharedPreferences("prefs", Context.MODE_PRIVATE);
        defSeed = ThemeColors.defaultSeed(c, 0);
    }

    int seed() {
        int s = sp.getInt("seed", defSeed);
        return s < 0 || s >= ThemeColors.SEEDS.length ? 0 : s;
    }

    void seed(int v) { sp.edit().putInt("seed", v).apply(); }

    boolean dark() { return sp.getBoolean("dark", true); }
    void dark(boolean v) { sp.edit().putBoolean("dark", v).apply(); }

    boolean wallpaper() { return sp.getBoolean("wallpaper", false); }
    void wallpaper(boolean v) { sp.edit().putBoolean("wallpaper", v).apply(); }

    /** true — цифры на главном открывают набор номера; false — запускают ячейку 1–9. */
    boolean dialDigits() { return sp.getBoolean("dial_digits", false); }
    void dialDigits(boolean v) { sp.edit().putBoolean("dial_digits", v).apply(); }

    /** Листание страниц клавишами * и # (по умолчанию выключено). */
    boolean starPoundPages() { return sp.getBoolean("star_pound_pages", false); }
    void starPoundPages(boolean v) { sp.edit().putBoolean("star_pound_pages", v).apply(); }

    boolean hideStatusBar() { return sp.getBoolean("hide_status", false); }
    void hideStatusBar(boolean v) { sp.edit().putBoolean("hide_status", v).apply(); }

    boolean customOrder() { return sp.getBoolean("custom_order", false); }
    void customOrder(boolean v) { sp.edit().putBoolean("custom_order", v).apply(); }

    /** false — сетка 2×2 (по умолчанию), true — 3×3. */
    boolean grid3() { return sp.getBoolean("grid3", false); }
    void grid3(boolean v) { sp.edit().putBoolean("grid3", v).apply(); }

    /** Material You, цветные значки на подложке или нетронутые значки Android. */
    int iconStyle() {
        if (!sp.contains("icon_style")) {
            return sp.getBoolean("themed_icons", true) ? ICONS_THEMED : ICONS_ORIGINAL;
        }
        int v = sp.getInt("icon_style", ICONS_THEMED);
        return v < ICONS_THEMED || v > ICONS_ANDROID ? ICONS_THEMED : v;
    }
    void iconStyle(int v) { sp.edit().putInt("icon_style", v).apply(); }

    /** Форма подложки и маски значков (не применяется в режиме «Как в Android»). */
    int iconShape() {
        int v = sp.getInt("icon_shape", IconShape.CIRCLE);
        return v < IconShape.CIRCLE || v > IconShape.TEARDROP ? IconShape.CIRCLE : v;
    }
    void iconShape(int v) { sp.edit().putInt("icon_shape", v).apply(); }

    /** Размер шрифта лаунчера: индекс в LauncherActivity.FONT_SCALES (1 — обычный). */
    int fontLevel() {
        int v = sp.getInt("font_level", 1);
        return v < 0 || v > 3 ? 1 : v;
    }
    void fontLevel(int v) { sp.edit().putInt("font_level", v).apply(); }

    /** true — красная кнопка на главном экране блокирует телефон. */
    boolean redKeyLock() { return sp.getBoolean("red_lock", true); }
    void redKeyLock(boolean v) { sp.edit().putBoolean("red_lock", v).apply(); }

    List<String> order() {
        String s = sp.getString("order", "");
        if (s.isEmpty()) return Collections.emptyList();
        return new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    void order(List<String> keys) {
        sp.edit().putString("order", TextUtils.join("\n", keys)).apply();
    }

    Set<String> hidden() {
        return new HashSet<>(sp.getStringSet("hidden", Collections.<String>emptySet()));
    }

    void hidden(Set<String> keys) {
        sp.edit().putStringSet("hidden", new HashSet<>(keys)).apply();
    }

    /** Пакеты, чьи значки уже один раз скрыты автоматически (AppRepository.STOCK_REPLACED). */
    Set<String> autoHidden() {
        return new HashSet<>(sp.getStringSet("auto_hidden", Collections.<String>emptySet()));
    }

    void autoHidden(Set<String> pkgs) {
        sp.edit().putStringSet("auto_hidden", new HashSet<>(pkgs)).apply();
    }
}
