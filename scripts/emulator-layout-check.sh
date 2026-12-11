#!/usr/bin/env bash
set -Eeuo pipefail
trap 'printf "::error::Layout check shell failure on line %s (%s)\n" "$LINENO" "$BASH_COMMAND"' ERR

adb shell wm size 1080x2280
adb shell wm density 400
mkdir -p emulator-screenshots

build_and_install() {
    local project="$1"
    ./gradlew --no-daemon -p "$project" :app:assembleDebug :app:assembleDebugAndroidTest &&
        adb install -r "$project/app/build/outputs/apk/debug/app-debug.apk" &&
        adb install -r "$project/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
}

instrument() {
    local log="$1"
    shift
    if adb shell am instrument -w "$@" com.accounthub.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$log" &&
        grep -q '^OK ([1-9][0-9]* test' "$log"; then
        return 0
    fi
    grep -Ei 'error in |failure in |AssertionError:|IllegalStateException:|Tests run:|INSTRUMENTATION_|^FAILURES|^OK |Exception' "$log" |
        head -30 |
        while IFS= read -r reason; do
            reason="${reason//%/%25}"
            printf '::warning::%s %s\n' "$log" "${reason//$'\r'/}"
        done || true
    echo "::error::Android instrumentation did not pass ($log)"
    return 1
}

pull_image() {
    local source="$1"
    local target="emulator-screenshots/$2"
    if adb exec-out run-as com.accounthub.app cat "files/layout-screenshots/$source" > "$target" && [[ -s "$target" ]]; then
        return 0
    fi
    rm -f "$target"
    return 1
}

comparison_images=(accounts-default relay-default settings-default)
if [[ -d "${RUNNER_TEMP:-}/account-hub-before" ]]; then
    if build_and_install "$RUNNER_TEMP/account-hub-before" &&
        instrument baseline-instrumentation.log -e class 'com.accounthub.app.CompactUiSmokeTest#captureDefaultInboxForComparison,com.accounthub.app.CompactUiSmokeTest#captureMainPagesForComparison'; then
        for name in inbox-360-default "${comparison_images[@]}"; do
            if pull_image "$name.png" "before-$name.png"; then
                adb shell run-as com.accounthub.app rm "files/layout-screenshots/$name.png"
            else
                echo "::warning::Baseline screenshot missing for $name"
            fi
        done
    else
        echo "::warning::The baseline comparison failed."
    fi
fi

build_and_install "$PWD"
status=0
instrument instrumentation.log || status=$?
for name in "${comparison_images[@]}" inbox-360-default layout-412-default layout-320-large-2x layout-failure mail-detail-large-2x mail-detail-html-dark account-editor-ime; do
    pull_image "$name.png" "$name.png" || true
done

adb shell run-as com.accounthub.app rm -f files/layout-screenshots/account-editor-ime.png
adb shell wm size 800x2280
original_font=$(adb shell settings get system font_scale | tr -d '\r')
adb shell settings put system font_scale 2.0
adb shell am force-stop com.accounthub.app
instrument narrow-instrumentation.log -e class 'com.accounthub.app.CompactUiSmokeTest#accountEditorKeepsSaveAboveTheKeyboard' || status=$?
pull_image account-editor-ime.png account-editor-320-2x-ime.png || true
if [[ "$original_font" == "null" || -z "$original_font" ]]; then
    adb shell settings delete system font_scale
else
    adb shell settings put system font_scale "$original_font"
fi
adb shell wm size 1080x2280

if (( status == 0 )); then
    adb shell am start -W -n com.accounthub.app/.ui.MainActivity
    sleep 4
    adb exec-out screencap -p > emulator-screenshots/accounts-home.png
fi
exit "$status"
