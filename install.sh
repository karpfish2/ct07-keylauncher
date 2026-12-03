#!/bin/bash
# Установка на подключённый телефон и запуск.
set -euo pipefail
cd "$(dirname "$0")"
PKG=io.github.keylauncher
# Если подключено несколько устройств — берём первое реальное (не эмулятор).
if [ -z "${ANDROID_SERIAL:-}" ]; then
    ANDROID_SERIAL=$(adb devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator-/ {print $1; exit}')
    export ANDROID_SERIAL
fi
adb install -r build/KeyLauncher.apk
# Разрешение, чтобы лаунчер сам убирал себя из «режима мыши» прошивки.
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS || true
# Права администратора только на блокировку экрана (красная кнопка на главном).
adb shell dpm set-active-admin $PKG/.LockAdmin >/dev/null 2>&1 || true
# Прошивка дописывает новые/обновлённые пакеты в mouse_support_list (курсор вместо кнопок).
cur=$(adb shell settings get global mouse_support_list | tr -d '\r')
if [[ "$cur" == *"$PKG"* ]]; then
    new=$(echo "$cur" | sed "s/$PKG,//g; s/,$PKG\$//; s/^$PKG\$//")
    adb shell settings put global mouse_support_list "'$new'"
fi
# Запуск «с нуля», чтобы прошивка заново решила, нужен ли курсор.
adb shell am force-stop $PKG
adb shell am start -n $PKG/.LauncherActivity
