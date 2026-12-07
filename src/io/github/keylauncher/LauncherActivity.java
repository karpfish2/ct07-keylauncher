package io.github.keylauncher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.keylauncher.AppRepository.App;

public final class LauncherActivity extends Activity {

    // пункты меню «Опции»
    private static final int O_MOVE = 1, O_HIDE = 2, O_INFO = 3, O_UNINSTALL = 4,
            O_HIDDEN = 5, O_SETTINGS = 6, O_SYSTEM = 7;
    // пункты «Настройки»
    private static final int S_COLOR = 1, S_THEME = 2, S_WALLPAPER = 3, S_DIGITS = 4,
            S_STATUS = 5, S_SORT = 6, S_GRID = 7, S_ICONS = 8, S_FONT = 9, S_REDLOCK = 10,
            S_SHAPE = 11, S_PAGES = 12;

    static final float[] FONT_SCALES = {0.88f, 1f, 1.15f, 1.3f};
    private static final String[] FONT_NAMES = {"Мелкий", "Обычный", "Крупный", "Огромный"};
    private static final String[] ICON_NAMES = {"Material You", "Цветные", "Как в Android"};
    private static final String[] SHAPE_NAMES = {"Круг", "Скруглённый", "Квадрат", "Капля"};

    private Prefs prefs;
    private HomeView home;
    private IconCache icons;
    private HandlerThread workerThread;
    private Handler worker, main;
    private ArrayList<App> hiddenApps = new ArrayList<>();
    private ArrayList<App> moveSnapshot;
    private int moveSnapshotFocus;
    private boolean hasFocus;

    private ContentObserver mouseObserver;

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            icons.clear();
            reload();
        }
    };

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            updateTime();
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            updateBattery(i);
        }
    };

    // ---------------- жизненный цикл ----------------

    @Override
    protected void onCreate(Bundle state) {
        // Как можно раньше — до того, как окно выйдет на экран и прошивка решит про курсор.
        MouseMode.removeSelf(this);
        super.onCreate(state);
        prefs = new Prefs(this);
        main = new Handler();
        workerThread = new HandlerThread("kl-bg", Process.THREAD_PRIORITY_BACKGROUND);
        workerThread.start();
        worker = new Handler(workerThread.getLooper());

        icons = new IconCache(getPackageManager(), getResources(), worker, main);
        home = new HomeView(this, icons);
        icons.onLoaded = new Runnable() {
            @Override
            public void run() {
                home.invalidate();
            }
        };
        applySettings();
        setContentView(home);

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pf.addDataScheme("package");
        registerReceiver(packageReceiver, pf);
        IntentFilter sd = new IntentFilter();
        sd.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);
        sd.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE);
        registerReceiver(packageReceiver, sd);

        // Прошивка может дописать нас в список в любой момент (например, при обновлении).
        mouseObserver = new ContentObserver(main) {
            @Override
            public void onChange(boolean self) {
                dropFromMouseList();
            }
        };
        getContentResolver().registerContentObserver(MouseMode.URI, false, mouseObserver);

        reload();
    }

    @Override
    protected void onDestroy() {
        getContentResolver().unregisterContentObserver(mouseObserver);
        unregisterReceiver(packageReceiver);
        workerThread.quit();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter tf = new IntentFilter(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, tf);
        Intent sticky = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) updateBattery(sticky);
        updateTime();
        dropFromMouseList();
    }

    /** Убрать себя из «режима мыши» прошивки (подробности — в MouseMode). */
    private void dropFromMouseList() {
        MouseMode.removeSelf(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(timeReceiver);
        unregisterReceiver(batteryReceiver);
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        hasFocus = focus;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Нажали Home, уже находясь на главном, — вернуться на первую страницу.
        boolean alreadyHome = hasFocus
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT) == 0;
        // На CT07 красная кнопка (сброс) работает как Home: в приложении — выход на главный,
        // на главном — блокировка, как на обычном кнопочном телефоне.
        if (home.moving) {
            cancelMove();
        } else if (home.menu != null) {
            home.menu = null;
        } else if (alreadyHome) {
            home.focus = 0;
            if (prefs.redKeyLock()) lockScreen();
        }
        home.invalidate();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            icons.clear();
            home.resetLayouts();
        }
    }

    @Override
    public void onBackPressed() {
        // Лаунчер не закрывается кнопкой «Назад».
    }

    // ---------------- данные ----------------

    private void reload() {
        AppRepository.load(this, prefs, worker, main, new AppRepository.Callback() {
            @Override
            public void onApps(ArrayList<App> visible, ArrayList<App> hidden) {
                applyApps(visible, hidden);
            }
        });
    }

    private void applyApps(ArrayList<App> visible, ArrayList<App> hidden) {
        {
            if (home.moving) cancelMove();
            App f = home.focused();
            String key = f != null ? f.key : null;
            home.apps = visible;
            hiddenApps = hidden;
            home.loaded = true;
            if (key != null) {
                for (int i = 0; i < visible.size(); i++) {
                    if (visible.get(i).key.equals(key)) { home.focus = i; break; }
                }
            }
            home.clampFocus();
            if (home.menu != null && home.menu.kind == MenuOverlay.HIDDEN) {
                home.menu = buildHidden(home.menu.parent, home.menu.sel);
            }
            home.invalidate();
        }
    }

    private void updateTime() {
        Date now = new Date();
        Locale loc = Locale.getDefault();
        boolean is24 = android.text.format.DateFormat.is24HourFormat(this);
        home.time = new SimpleDateFormat(is24 ? "H:mm" : "h:mm", loc).format(now);
        String pattern = android.text.format.DateFormat.getBestDateTimePattern(loc, "EEEdMMMM");
        String date = new SimpleDateFormat(pattern, loc).format(now);
        home.date = date.isEmpty() ? date : date.substring(0, 1).toUpperCase(loc) + date.substring(1);
        home.invalidate();
    }

    private void updateBattery(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        home.battery = level < 0 || scale <= 0 ? -1 : level * 100 / scale;
        home.charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        home.invalidate();
    }

    private void applySettings() {
        home.t = ThemeColors.from(ThemeColors.SEEDS[prefs.seed()], prefs.dark());
        home.digitHints = !prefs.dialDigits();
        home.wallpaper = prefs.wallpaper();
        home.setFontScale(FONT_SCALES[prefs.fontLevel()]);
        int n = prefs.grid3() ? 3 : 2;
        home.setGrid(n, n, prefs.iconStyle(), prefs.iconShape());
        home.clampFocus();

        Window w = getWindow();
        if (home.wallpaper) {
            w.setFormat(PixelFormat.TRANSLUCENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
            w.setFormat(PixelFormat.OPAQUE);
        }
        if (prefs.hideStatusBar()) {
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(home.wallpaper ? 0x66000000 : home.t.surface);
        int vis = (!home.t.dark && !home.wallpaper) ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0;
        home.setSystemUiVisibility(vis);
        home.invalidate();
    }

    // ---------------- клавиши ----------------

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (home.menu != null) {
            if (menuKey(code, e)) return true;
            return super.onKeyDown(code, e);
        }
        if (home.moving) {
            if (moveKey(code, e)) return true;
            return super.onKeyDown(code, e);
        }
        boolean first = e.getRepeatCount() == 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: home.navigate(HomeView.UP); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: home.navigate(HomeView.DOWN); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: home.navigate(HomeView.LEFT); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: home.navigate(HomeView.RIGHT); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // Запуск — по отпусканию; долгое нажатие открывает «Опции».
                if (first) e.startTracking();
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SOFT_LEFT:
                if (first) openOptions();
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_SOFT_RIGHT:
                if (first) closeBackgroundApps();
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (prefs.starPoundPages()) home.flipPage(-1);
                return true;
            case KeyEvent.KEYCODE_POUND:
                if (prefs.starPoundPages()) home.flipPage(1);
                return true;
            case KeyEvent.KEYCODE_CALL:
                if (first) openDialer(null);
                return true;
            default:
                if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
                    if (first) digit(code - KeyEvent.KEYCODE_0);
                    return true;
                }
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyLongPress(int code, KeyEvent e) {
        if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)
                && home.menu == null && !home.moving) {
            openOptions();
            return true;
        }
        return super.onKeyLongPress(code, e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (home.menu == null && !home.moving && e.isTracking() && !e.isCanceled()
                        && (e.getFlags() & KeyEvent.FLAG_CANCELED_LONG_PRESS) == 0) {
                    launch(home.focused());
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SOFT_LEFT:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_SOFT_RIGHT:
            case KeyEvent.KEYCODE_CALL:
                return true;
        }
        return super.onKeyUp(code, e);
    }

    private void digit(int n) {
        if (prefs.dialDigits()) {
            openDialer(String.valueOf(n));
            return;
        }
        if (n == 0 || n > home.perPage) {
            if (n == 0) home.focus = 0;
            home.invalidate();
            return;
        }
        int g = home.page() * home.perPage + n - 1;
        if (g < home.apps.size()) {
            home.focus = g;
            home.invalidate();
            launch(home.apps.get(g));
        }
    }

    private boolean moveKey(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: home.navigate(HomeView.UP); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: home.navigate(HomeView.DOWN); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: home.navigate(HomeView.LEFT); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: home.navigate(HomeView.RIGHT); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SOFT_LEFT:
                if (e.getRepeatCount() == 0) finishMove();
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_SOFT_RIGHT:
                if (e.getRepeatCount() == 0) cancelMove();
                return true;
        }
        return code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9
                || code == KeyEvent.KEYCODE_STAR || code == KeyEvent.KEYCODE_POUND;
    }

    private boolean menuKey(int code, KeyEvent e) {
        MenuOverlay m = home.menu;
        boolean first = e.getRepeatCount() == 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: m.move(-1); home.invalidate(); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: m.move(1); home.invalidate(); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (first) onMenuSelect(m, m.selected());
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_SOFT_RIGHT:
                if (first) { home.menu = m.parent; home.invalidate(); }
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SOFT_LEFT:
                if (first) { home.menu = null; home.invalidate(); }
                return true;
        }
        if (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9) {
            int idx = code - KeyEvent.KEYCODE_1;
            if (first && idx < m.items.size() && m.items.get(idx).enabled) {
                m.select(idx);
                onMenuSelect(m, m.selected());
            }
            return true;
        }
        return code == KeyEvent.KEYCODE_0 || code == KeyEvent.KEYCODE_STAR
                || code == KeyEvent.KEYCODE_POUND || code == KeyEvent.KEYCODE_CALL;
    }

    // ---------------- меню ----------------

    private void show(MenuOverlay m) {
        home.menu = m;
        home.invalidate();
    }

    private void openOptions() {
        App a = home.focused();
        MenuOverlay m = new MenuOverlay(MenuOverlay.OPTIONS, a != null ? a.label : "Меню", null);
        if (a != null) {
            if (home.apps.size() > 1) m.add(O_MOVE, "Переместить");
            m.add(O_HIDE, "Скрыть с экрана");
            m.add(O_INFO, "О приложении");
            if (!a.system) m.add(O_UNINSTALL, "Удалить");
        }
        m.add(O_HIDDEN, "Скрытые приложения").value = String.valueOf(hiddenApps.size());
        m.add(O_SETTINGS, "Настройки лаунчера");
        m.add(O_SYSTEM, "Настройки телефона");
        m.select(0);
        show(m);
    }

    private MenuOverlay buildSettings(MenuOverlay parent, int sel) {
        MenuOverlay m = new MenuOverlay(MenuOverlay.SETTINGS, "Настройки лаунчера", parent);
        int s = prefs.seed();
        MenuOverlay.Item c = m.add(S_COLOR, "Цвет");
        c.value = ThemeColors.SEED_NAMES[s];
        c.swatch = ThemeColors.SEEDS[s];
        m.add(S_GRID, "Сетка").value = prefs.grid3() ? "3×3" : "2×2";
        m.add(S_FONT, "Шрифт").value = FONT_NAMES[prefs.fontLevel()];
        int style = prefs.iconStyle();
        m.add(S_ICONS, "Стиль иконок").value = ICON_NAMES[style];
        MenuOverlay.Item shape = m.add(S_SHAPE, "Форма иконок");
        shape.value = style == Prefs.ICONS_ANDROID ? "Без фона" : SHAPE_NAMES[prefs.iconShape()];
        shape.enabled = style != Prefs.ICONS_ANDROID;
        m.add(S_REDLOCK, "Красная кнопка").value = prefs.redKeyLock() ? "Блокировка" : "Только домой";
        m.add(S_THEME, "Тема").value = prefs.dark() ? "Тёмная" : "Светлая";
        m.add(S_WALLPAPER, "Обои").value = prefs.wallpaper() ? "Показывать" : "Нет";
        m.add(S_DIGITS, "Цифры 1–9").value = prefs.dialDigits() ? "Набор номера" : "Запуск";
        m.add(S_PAGES, "Листание * / #").value = prefs.starPoundPages() ? "Включено" : "Выключено";
        m.add(S_STATUS, "Строка состояния").value = prefs.hideStatusBar() ? "Скрыта" : "Видна";
        m.add(S_SORT, "Порядок").value = prefs.customOrder() ? "Свой" : "По алфавиту";
        m.select(sel);
        return m;
    }

    private MenuOverlay buildColors(MenuOverlay parent) {
        MenuOverlay m = new MenuOverlay(MenuOverlay.COLOR, "Цвет акцента", parent);
        int cur = prefs.seed();
        for (int i = 0; i < ThemeColors.SEEDS.length; i++) {
            MenuOverlay.Item it = m.add(i, ThemeColors.SEED_NAMES[i]);
            it.swatch = ThemeColors.SEEDS[i];
            it.checked = i == cur;
        }
        m.select(cur);
        return m;
    }

    private MenuOverlay buildHidden(MenuOverlay parent, int sel) {
        MenuOverlay m = new MenuOverlay(MenuOverlay.HIDDEN, "Скрытые приложения", parent);
        if (hiddenApps.isEmpty()) {
            m.add(0, "Нет скрытых приложений").enabled = false;
        } else {
            for (int i = 0; i < hiddenApps.size(); i++) {
                MenuOverlay.Item it = m.add(i, hiddenApps.get(i).label);
                it.value = "Показать";
                it.tag = hiddenApps.get(i);
            }
        }
        m.select(sel);
        return m;
    }

    private void onMenuSelect(MenuOverlay m, MenuOverlay.Item it) {
        if (it == null) return;
        App a = home.focused();
        switch (m.kind) {
            case MenuOverlay.OPTIONS:
                switch (it.id) {
                    case O_MOVE: home.menu = null; startMove(); break;
                    case O_HIDE: home.menu = null; hide(a); break;
                    case O_INFO:
                        home.menu = null;
                        if (a != null) start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", a.cn.getPackageName(), null)));
                        break;
                    case O_UNINSTALL:
                        home.menu = null;
                        if (a != null) start(new Intent(Intent.ACTION_DELETE,
                                Uri.fromParts("package", a.cn.getPackageName(), null)));
                        break;
                    case O_HIDDEN: home.menu = buildHidden(m, 0); break;
                    case O_SETTINGS: home.menu = buildSettings(m, 0); break;
                    case O_SYSTEM: home.menu = null; start(new Intent(Settings.ACTION_SETTINGS)); break;
                }
                break;

            case MenuOverlay.SETTINGS:
                switch (it.id) {
                    case S_COLOR: home.menu = buildColors(m); break;
                    case S_THEME: prefs.dark(!prefs.dark()); break;
                    case S_GRID: prefs.grid3(!prefs.grid3()); break;
                    case S_ICONS: prefs.iconStyle((prefs.iconStyle() + 1) % ICON_NAMES.length); break;
                    case S_SHAPE: prefs.iconShape((prefs.iconShape() + 1) % SHAPE_NAMES.length); break;
                    case S_REDLOCK: prefs.redKeyLock(!prefs.redKeyLock()); break;
                    case S_FONT: prefs.fontLevel((prefs.fontLevel() + 1) % FONT_SCALES.length); break;
                    case S_WALLPAPER: prefs.wallpaper(!prefs.wallpaper()); break;
                    case S_DIGITS: prefs.dialDigits(!prefs.dialDigits()); break;
                    case S_PAGES: prefs.starPoundPages(!prefs.starPoundPages()); break;
                    case S_STATUS: prefs.hideStatusBar(!prefs.hideStatusBar()); break;
                    case S_SORT:
                        if (prefs.customOrder()) {
                            prefs.customOrder(false);
                            reload();
                        } else {
                            saveOrder();
                        }
                        break;
                }
                if (it.id != S_COLOR) {
                    applySettings();
                    home.menu = buildSettings(m.parent, m.sel);
                }
                break;

            case MenuOverlay.COLOR:
                prefs.seed(it.id);
                applySettings();
                home.menu = buildSettings(m.parent.parent, 0);
                break;

            case MenuOverlay.HIDDEN:
                App h = (App) it.tag;
                if (h != null) {
                    Set<String> hidden = prefs.hidden();
                    hidden.remove(h.key);
                    prefs.hidden(hidden);
                    hiddenApps.remove(h);
                    home.menu = buildHidden(m.parent, m.sel);
                    reload();
                }
                break;
        }
        home.invalidate();
    }

    // ---------------- действия ----------------

    private void lockScreen() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, LockAdmin.class);
        if (dpm.isAdminActive(admin)) {
            dpm.lockNow();
        } else {
            // Один раз попросить права (диалог системы управляется кнопками).
            Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Нужно только для блокировки телефона красной кнопкой.");
            start(i);
        }
    }

    private boolean cleaning;

    /**
     * Закрыть фоновые приложения. Android 6 позволяет обычному приложению убивать только
     * процессы в фоне (cached/empty): музыка с уведомлением, звонилка, клавиатура и
     * системные службы не затрагиваются, будильники продолжают работать.
     */
    private void closeBackgroundApps() {
        if (cleaning) return;
        cleaning = true;
        home.showSnack("Закрываю фоновые приложения…", 0);
        final ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        final PackageManager pm = getPackageManager();
        final String self = getPackageName();
        worker.post(new Runnable() {
            @Override
            public void run() {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                long before = mi.availMem;
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    if (ai.packageName.equals(self)) continue;
                    try {
                        am.killBackgroundProcesses(ai.packageName);
                    } catch (Exception ignored) {
                    }
                }
                SystemClock.sleep(800); // дать системе вернуть память
                am.getMemoryInfo(mi);
                final long freedMb = Math.max(0, mi.availMem - before) / (1024 * 1024);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cleaning = false;
                        home.showSnack(freedMb > 0
                                ? "Освобождено " + freedMb + " МБ"
                                : "Фоновых приложений нет", 3000);
                    }
                });
            }
        });
    }

    private void hide(App a) {
        if (a == null) return;
        Set<String> hidden = prefs.hidden();
        hidden.add(a.key);
        prefs.hidden(hidden);
        home.apps.remove(a);
        hiddenApps.add(a);
        home.clampFocus();
        home.invalidate();
    }

    private void startMove() {
        if (home.focused() == null) return;
        moveSnapshot = new ArrayList<>(home.apps);
        moveSnapshotFocus = home.focus;
        home.moving = true;
        home.invalidate();
    }

    private void finishMove() {
        home.moving = false;
        moveSnapshot = null;
        saveOrder();
        home.invalidate();
    }

    private void cancelMove() {
        if (moveSnapshot != null) {
            home.apps = moveSnapshot;
            home.focus = moveSnapshotFocus;
            home.clampFocus();
        }
        moveSnapshot = null;
        home.moving = false;
        home.invalidate();
    }

    private void saveOrder() {
        List<String> keys = new ArrayList<>(home.apps.size() + hiddenApps.size());
        for (App x : home.apps) keys.add(x.key);
        HashSet<String> seen = new HashSet<>(keys);
        for (App x : hiddenApps) if (seen.add(x.key)) keys.add(x.key);
        prefs.order(keys);
        prefs.customOrder(true);
    }

    private void launch(App a) {
        if (a == null) return;
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(a.cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        start(i);
    }

    private void openDialer(String number) {
        if (number == null) {
            if (start(new Intent(Intent.ACTION_CALL_BUTTON), false)) return;
            start(new Intent(Intent.ACTION_DIAL));
        } else {
            start(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)));
        }
    }

    private void start(Intent i) {
        start(i, true);
    }

    private boolean start(Intent i, boolean toast) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception ex) {
            if (toast) Toast.makeText(this, "Не удалось открыть", Toast.LENGTH_SHORT).show();
            return false;
        }
    }
}
