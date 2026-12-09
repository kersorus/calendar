#!/usr/bin/env bash
# Runs against the disposable Android emulator started by the workflow.
set -euo pipefail
python3 reminder/tests/test_transfer.py "$RUNNER_TEMP"/reminder-v1/reminder/build/outputs/apk/debug/*.apk reminder/build/outputs/apk/debug/*.apk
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
check_tests "OK (5 tests)" -e class "$suite" -e orientation portrait
set_display 2160x1080 land
check_tests "OK (1 test)" -e class "$suite#testCalendarEntryAndPerDateCheckbox" -e orientation landscape
