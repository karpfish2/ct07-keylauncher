package io.github.keylauncher;

import java.util.Locale;

/**
 * Однотонные глифы в стиле Material You (themed icons) для известных приложений.
 * Поиск по ключевым словам в имени пакета/активити; 0 — глифа нет, рисуется буква.
 */
final class Glyphs {
    private Glyphs() {}

    private static final String[] KEYS = {
            "dialer", "contacts", "people", "mms", "messag", "sms", "camera", "gallery", "photo",
            "music", "browser", "chrome", "calendar", "deskclock", "clock", "alarm", "calculator",
            "filemanager", "files", "documents", "fmradio", "radio", "soundrecorder", "recorder",
            "flashlight", "torch", "stk", "utk", "settings", "datatransfer", "backup", "email",
            "exchange", "gm", "video", "download", "phone",
    };
    private static final int[] IDS = {
            R.drawable.g_phone, R.drawable.g_person, R.drawable.g_person, R.drawable.g_sms,
            R.drawable.g_sms, R.drawable.g_sms, R.drawable.g_camera, R.drawable.g_image,
            R.drawable.g_image, R.drawable.g_music, R.drawable.g_globe, R.drawable.g_globe,
            R.drawable.g_event, R.drawable.g_clock, R.drawable.g_clock, R.drawable.g_clock,
            R.drawable.g_calc, R.drawable.g_folder, R.drawable.g_folder, R.drawable.g_folder,
            R.drawable.g_radio, R.drawable.g_radio, R.drawable.g_mic, R.drawable.g_mic,
            R.drawable.g_flashlight, R.drawable.g_flashlight, R.drawable.g_sim, R.drawable.g_sim,
            R.drawable.g_settings, R.drawable.g_restore, R.drawable.g_restore, R.drawable.g_email,
            R.drawable.g_email, R.drawable.g_email, R.drawable.g_video, R.drawable.g_download,
            R.drawable.g_phone,
    };

    static int find(String pkg, String cls) {
        String p = pkg.toLowerCase(Locale.ROOT);
        String c = cls.toLowerCase(Locale.ROOT);
        // Сначала по последнему сегменту пакета (точнее), затем по всему имени.
        String last = p.substring(p.lastIndexOf('.') + 1);
        for (int i = 0; i < KEYS.length; i++) if (last.contains(KEYS[i])) return IDS[i];
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i].length() > 3 && (p.contains(KEYS[i]) || c.contains(KEYS[i]))) return IDS[i];
        }
        return 0;
    }
}
