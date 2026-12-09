#!/usr/bin/env bash
# Runs against the disposable Android emulator started by the workflow.
set -euo pipefail
if [[ ${1:-} != languages ]]; then
    python3 reminder/tests/test_transfer.py "$RUNNER_TEMP"/reminder-v1/reminder/build/outputs/apk/debug/*.apk \
        "$RUNNER_TEMP"/reminder-v11/reminder/build/outputs/apk/debug/*.apk \
        "$RUNNER_TEMP"/reminder-v12/reminder/build/outputs/apk/debug/*.apk reminder/build/outputs/apk/debug/*.apk
fi
adb install -r -g reminder/build/outputs/apk/debug/*.apk
adb install -r -t reminder/build/outputs/apk/androidTest/debug/*.apk
runner=com.kersorus.reminder.test/android.test.InstrumentationTestRunner
suite=com.kersorus.reminder.ReminderDeviceTest
log=$(mktemp)
trap 'rm -f "$log"' EXIT

check_tests() {
    local expected=$1
    shift
    adb shell am instrument -w "$@" "$runner" | tee "$log"
    if ! grep -Fq "$expected" "$log"; then
        adb logcat -d -s AndroidRuntime Instrumentation ActivityManager:E
        return 1
    fi
}

if [[ ${1:-} == languages ]]; then
    check_tests "OK (1 test)" -e class "$suite#testLanguageSwitchUpdatesSupportAndReminders"
    exit 0
fi

adb shell cmd locale set-app-locales com.kersorus.reminder --user 0 --locales ru

set_display() {
    local size=$1 orientation=$2 config
    adb shell wm size "$size"
    for ((attempt=0; attempt<20; attempt++)); do
        config=$(adb shell am get-config)
        if [[ "$config" == *"-$orientation-"* ]]; then
            echo "$config"
            return
        fi
        sleep 1
    done
    adb shell dumpsys window displays
    return 1
}

# Fix the logical display geometry before launching either activity. This also applies
# while the portrait-only emulator launcher is between instrumentation runs.
adb shell wm fixed-to-user-rotation enabled
adb shell wm user-rotation lock 0
adb shell wm density 420
set_display 1080x2160 port
check_tests "OK (9 tests)" -e class "$suite" -e orientation portrait
check_tests "OK (1 test)" -e class com.kersorus.reminder.DriveProtocolTest
set_display 2160x1080 land
check_tests "OK (1 test)" -e class "$suite#testCalendarEntryAndPerDateCheckbox" -e orientation landscape
set_display 880x1840 port
adb shell settings put system font_scale 1.35
check_tests "OK (1 test)" -e class "$suite#testReadableRepeatControls" -e orientation portrait
mkdir -p "$RUNNER_TEMP/reminder-screens"
for name in editor-1 editor-2 repeat-normal repeat-large settings-dark settings-en; do
    adb exec-out run-as com.kersorus.reminder cat "files/review-$name.png" > "$RUNNER_TEMP/reminder-screens/$name.png"
    test -s "$RUNNER_TEMP/reminder-screens/$name.png"
done
