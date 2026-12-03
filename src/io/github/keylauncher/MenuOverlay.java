package io.github.keylauncher;

import java.util.ArrayList;

/** Модель bottom-sheet меню. Рисует его HomeView, клавиши обрабатывает LauncherActivity. */
final class MenuOverlay {
    static final int OPTIONS = 1, SETTINGS = 2, COLOR = 3, HIDDEN = 4;

    static final class Item {
        final int id;
        final String label;
        String value;
        int swatch;
        boolean checked;
        boolean enabled = true;
        Object tag;

        Item(int id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    final int kind;
    final String title;
    final MenuOverlay parent;
    final ArrayList<Item> items = new ArrayList<>();
    int sel, top;
    /** Сколько пунктов помещается — выставляет HomeView при отрисовке. */
    int visible = 1;

    MenuOverlay(int kind, String title, MenuOverlay parent) {
        this.kind = kind;
        this.title = title;
        this.parent = parent;
    }

    Item add(int id, String label) {
        Item i = new Item(id, label);
        items.add(i);
        return i;
    }

    void select(int index) {
        if (items.isEmpty()) return;
        sel = Math.max(0, Math.min(index, items.size() - 1));
        if (!items.get(sel).enabled) move(1);
        ensureVisible();
    }

    void move(int dir) {
        int n = items.size();
        if (n == 0) return;
        for (int k = 0; k < n; k++) {
            sel = (sel + dir + n) % n;
            if (items.get(sel).enabled) break;
        }
        ensureVisible();
    }

    void ensureVisible() {
        if (sel < top) top = sel;
        if (sel >= top + visible) top = sel - visible + 1;
        int maxTop = Math.max(0, items.size() - visible);
        if (top > maxTop) top = maxTop;
        if (top < 0) top = 0;
    }

    Item selected() {
        if (items.isEmpty()) return null;
        Item i = items.get(sel);
        return i.enabled ? i : null;
    }
}
