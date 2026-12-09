#!/usr/bin/env bash
# Runs against the disposable Android emulator started by the workflow.
set -euo pipefail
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

adb shell wm user-rotation lock 0
check_tests "OK (2 tests)" -e class "$suite" -e orientation portrait
adb shell wm user-rotation lock 1
check_tests "OK (1 test)" -e class "$suite#testCalendarEntryAndPerDateCheckbox" -e orientation landscape
