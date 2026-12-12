#!/usr/bin/env bash
set -uo pipefail

ARTIFACT_DIR="${CI_ARTIFACTS:-${GITHUB_WORKSPACE:-$PWD}/ci-artifacts}"
LOGCAT_PID=""
ACTIVE_ATTEMPT=""
mkdir -p "$ARTIFACT_DIR"

start_attempt_capture() {
    local attempt="$1"
    ACTIVE_ATTEMPT="$attempt"

    # Do not clear logcat here. The SystemUI ANR can happen during emulator
    # initialization, before Gradle instrumentation starts.
    adb logcat -v threadtime > "$ARTIFACT_DIR/$attempt-android-emulator-logcat.txt" 2>&1 &
    LOGCAT_PID=$!
}

finish_attempt_capture() {
    local attempt="$1"
    local target="$ARTIFACT_DIR/$attempt-test-reports"

    sleep 2
    if [[ -n "$LOGCAT_PID" ]]; then
        kill "$LOGCAT_PID" 2>/dev/null || true
        wait "$LOGCAT_PID" 2>/dev/null || true
        LOGCAT_PID=""
    fi

    adb logcat -b crash -d -v threadtime \
        > "$ARTIFACT_DIR/$attempt-android-crash-buffer.txt" 2>&1 || true
    adb shell dumpsys dropbox --print \
        > "$ARTIFACT_DIR/$attempt-android-dropbox.txt" 2>&1 || true
    adb shell dumpsys activity activities \
        > "$ARTIFACT_DIR/$attempt-android-activity-state.txt" 2>&1 || true
    # Capture the accessibility hierarchy after instrumentation has released UiAutomator.
    # This is particularly useful when an offline-reader test cannot locate its state marker.
    timeout 20s adb shell uiautomator dump /sdcard/copyacgn-window.xml \
        >/dev/null 2>&1 || true
    adb shell cat /sdcard/copyacgn-window.xml \
        > "$ARTIFACT_DIR/$attempt-android-window-hierarchy.xml" 2>&1 || true

    mkdir -p "$target"
    if [[ -d androidApp/build/reports/androidTests/connected ]]; then
        cp -a androidApp/build/reports/androidTests/connected "$target/android-reports"
    fi
    if [[ -d androidApp/build/outputs/androidTest-results/connected ]]; then
        cp -a androidApp/build/outputs/androidTest-results/connected "$target/android-test-results"
    fi
}

wait_for_android_boot() {
    local elapsed=0
    local boot_state=""

    adb wait-for-device
    while (( elapsed < 360 )); do
        boot_state="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"
        if [[ "$boot_state" == "1" ]]; then
            break
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done

    if [[ "$boot_state" != "1" ]]; then
        echo "Android emulator did not report sys.boot_completed=1 within 360 seconds."
        return 1
    fi

    adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
    adb shell wm dismiss-keyguard >/dev/null 2>&1 || true

    # Google APIs images may continue heavy first-boot service initialization
    # after sys.boot_completed. Keep logcat running while services settle.
    sleep 20
}

run_smoke_tests() {
    local attempt="$1"
    local test_status=0

    echo "=== Android instrumentation smoke tests: $attempt ==="
    ./gradlew --no-daemon :androidApp:connectedDebugAndroidTest --stacktrace
    test_status=$?
    finish_attempt_capture "$attempt"
    return "$test_status"
}

systemui_anr_detected() {
    local attempt="$1"
    local log_file="$ARTIFACT_DIR/$attempt-android-emulator-logcat.txt"
    local ui_dump=""

    if [[ -f "$log_file" ]] && grep -q "ANR in com.android.systemui" "$log_file"; then
        return 0
    fi

    # A modal ANR dialog can survive until this script starts, even if its
    # original log line has rolled out of the ring buffer. Inspect the window.
    timeout 15s adb shell uiautomator dump /sdcard/copyacgn-window.xml \
        >/dev/null 2>&1 || true
    ui_dump="$(timeout 10s adb shell cat /sdcard/copyacgn-window.xml 2>/dev/null || true)"
    if grep -Fq "System UI isn't responding" <<< "$ui_dump"; then
        echo "Detected existing System UI ANR dialog in the current window hierarchy." \
            >> "$log_file"
        return 0
    fi

    return 1
}

# The emulator-runner has already created the AVD. Start capturing immediately,
# before waiting for boot completion or the service-settling interval.
adb wait-for-device
start_attempt_capture "attempt-1"
wait_for_android_boot
boot_status=$?
if (( boot_status != 0 )); then
    finish_attempt_capture "attempt-1"
    exit "$boot_status"
fi

if run_smoke_tests "attempt-1"; then
    echo "Android UI smoke tests passed on the first attempt."
    exit 0
else
    first_status=$?
fi

if systemui_anr_detected "attempt-1"; then
    echo "Detected an Android SystemUI ANR during the first test attempt."
    echo "Rebooting the emulator and retrying once; application/test failures are not retried."

    adb reboot || true
    adb wait-for-device
    start_attempt_capture "attempt-2"
    wait_for_android_boot
    boot_status=$?
    if (( boot_status != 0 )); then
        finish_attempt_capture "attempt-2"
        exit "$boot_status"
    fi

    if run_smoke_tests "attempt-2"; then
        echo "Android UI smoke tests passed after recovering from the SystemUI ANR."
        exit 0
    else
        second_status=$?
        echo "Android UI smoke tests still fail after the single SystemUI-ANR recovery attempt."
        exit "$second_status"
    fi
fi

echo "Android UI smoke tests failed without a recognized SystemUI ANR; not retrying application/test failures."
exit "$first_status"
