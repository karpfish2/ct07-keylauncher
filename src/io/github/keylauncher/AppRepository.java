package io.github.keylauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.text.StaticLayout;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Список приложений: запрос к PackageManager, сортировка, скрытые — всё в фоновом потоке. */
final class AppRepository {

    static final class App {
        final String key;
        final ComponentName cn;
        final String label;
        final boolean system;
        /** Глиф Material You (res id) или 0 — тогда рисуется первая буква. */
        final int glyph;
        final String letter;
        /** Кеш раскладки подписи (2 строки с многоточием), строится при первой отрисовке. */
        StaticLayout layout;
        int layoutW;

        App(ComponentName cn, String label, boolean system) {
            this.cn = cn;
            this.key = cn.flattenToShortString();
            this.label = label;
            this.system = system;
            this.glyph = Glyphs.find(cn.getPackageName(), cn.getClassName());
            int cp = label.isEmpty() ? '?' : label.codePointAt(0);
            this.letter = new String(Character.toChars(cp)).toUpperCase();
        }
    }

    interface Callback {
        void onApps(ArrayList<App> visible, ArrayList<App> hidden);
    }

    /**
     * Стоковые приложения, заменённые своими (KeyContacts, KeyPhone, KeySMS), но которые нельзя удалять:
     * Contacts импортирует SIM-контакты в провайдер, Dialer показывает экран экстренного вызова,
     * Mms принимает сотовое вещание (экстренные оповещения), OMACP и индикатор голосовой почты.
     * Их значки скрываются один раз; вернуть можно через «Скрытые приложения», повторно не скроются.
     */
    private static final String[] STOCK_REPLACED = {"com.android.contacts", "com.android.dialer", "com.android.mms"};

    private AppRepository() {}

    static void load(Context ctx, final Prefs prefs, Handler worker, final Handler main, final Callback cb) {
        final PackageManager pm = ctx.getPackageManager();
        final String self = ctx.getPackageName();
        final boolean custom = prefs.customOrder();
        final List<String> order = prefs.order();
        final Set<String> hidden = prefs.hidden();
        final Set<String> autoHidden = prefs.autoHidden();

        worker.post(new Runnable() {
          @Override
          public void run() {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(intent, 0);
            ArrayList<App> all = new ArrayList<>(list.size());
            HashSet<String> seen = new HashSet<>();
            for (ResolveInfo ri : list) {
                ActivityInfo ai = ri.activityInfo;
                if (self.equals(ai.packageName)) continue;
                CharSequence l = ri.loadLabel(pm);
                String label = l == null ? ai.packageName : l.toString().trim();
                boolean sys = (ai.applicationInfo.flags
                        & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                App a = new App(new ComponentName(ai.packageName, ai.name), label, sys);
                if (seen.add(a.key)) all.add(a);
            }

            boolean changed = false;
            HashSet<String> applied = new HashSet<>();
            for (App a : all) {
                String pkg = a.cn.getPackageName();
                if (autoHidden.contains(pkg) || !isStockReplaced(pkg)) continue;
                hidden.add(a.key);
                applied.add(pkg);
                changed = true;
            }
            if (changed) {
                autoHidden.addAll(applied);
                prefs.hidden(hidden);
                prefs.autoHidden(autoHidden);
            }

            final Collator col = Collator.getInstance();
            col.setStrength(Collator.PRIMARY);
            Collections.sort(all, new Comparator<App>() {
                @Override
                public int compare(App x, App y) {
                    return col.compare(x.label, y.label);
                }
            });

            if (custom && !order.isEmpty()) {
                final HashMap<String, Integer> pos = new HashMap<>();
                for (int k = 0; k < order.size(); k++) pos.put(order.get(k), k);
                // Сортировка стабильная: новые приложения (нет в порядке) уходят в конец по алфавиту.
                Collections.sort(all, new Comparator<App>() {
                    @Override
                    public int compare(App x, App y) {
                        Integer px = pos.get(x.key), py = pos.get(y.key);
                        return Integer.compare(px == null ? Integer.MAX_VALUE : px,
                                py == null ? Integer.MAX_VALUE : py);
                    }
                });
            }

            final ArrayList<App> vis = new ArrayList<>(all.size());
            final ArrayList<App> hid = new ArrayList<>();
            for (App a : all) (hidden.contains(a.key) ? hid : vis).add(a);
            main.post(new Runnable() {
                @Override
                public void run() {
                    cb.onApps(vis, hid);
                }
            });
          }
        });
    }

    private static boolean isStockReplaced(String pkg) {
        for (String p : STOCK_REPLACED) if (p.equals(pkg)) return true;
        return false;
    }
}
