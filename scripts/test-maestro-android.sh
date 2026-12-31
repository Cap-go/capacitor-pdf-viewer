#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
EXAMPLE_DIR="$ROOT_DIR/example-app"
APK_PATH="$EXAMPLE_DIR/android/app/build/outputs/apk/debug/app-debug.apk"
RESULTS_DIR="$ROOT_DIR/maestro-results"
FLOW_PATH="${CAPGO_MAESTRO_FLOW_PATH:-$ROOT_DIR/example-app/.maestro/background-color/background-color-auto.yaml}"
APP_ID="app.capgo.pdfviewer"
# Reuse an existing APK only when the caller asks for it, so a stale build never hides source changes.
SKIP_BUILD="${CAPGO_MAESTRO_SKIP_BUILD:-0}"

if [[ ! -d "$FLOW_PATH" && ! -f "$FLOW_PATH" ]]; then
  echo "Maestro flow path not found: $FLOW_PATH" >&2
  exit 1
fi

# The fullscreen flow needs the example app built with VITE_MAESTRO_FULLSCREEN_BG=1; every other flow uses inline.
if [[ "$(basename "$FLOW_PATH")" == *fullscreen* ]]; then
  VIEW_MODE="fullscreen"
  EXAMPLE_BUILD_SCRIPT="build:maestro-e2e"
else
  VIEW_MODE="inline"
  EXAMPLE_BUILD_SCRIPT="build"
fi

if ! command -v adb >/dev/null 2>&1; then
  echo "adb is required to run Android Maestro tests." >&2
  exit 1
fi

USE_LOGCAT_E2E="${CAPGO_MAESTRO_ANDROID_LOGCAT:-0}"

if [[ "$USE_LOGCAT_E2E" != "1" ]] && ! command -v maestro >/dev/null 2>&1; then
  echo "maestro is required to run Android Maestro tests." >&2
  exit 1
fi

# The run clears the example app's state, so the target must be chosen explicitly.
DEVICE_ID="${CAPGO_MAESTRO_ANDROID_DEVICE_ID:-}"

if [[ -z "$DEVICE_ID" ]]; then
  echo "Set CAPGO_MAESTRO_ANDROID_DEVICE_ID to a disposable device or emulator (see adb devices)." >&2
  exit 1
fi

wait_for_device() {
  local timeout_seconds="${CAPGO_MAESTRO_EMULATOR_BOOT_TIMEOUT_SECONDS:-180}"
  local deadline=$((SECONDS + timeout_seconds))

  while ((SECONDS < deadline)); do
    local state boot_completed
    state="$(adb -s "$DEVICE_ID" get-state 2>/dev/null | tr -d '\r' || true)"
    if [[ "$state" == "device" ]]; then
      boot_completed="$(adb -s "$DEVICE_ID" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
      if [[ "$boot_completed" == "1" ]]; then
        return 0
      fi
    fi
    sleep 2
  done

  echo "Android device $DEVICE_ID did not finish booting within ${timeout_seconds} seconds." >&2
  exit 1
}

if [[ "$SKIP_BUILD" != "1" ]]; then
  if [[ ! -d "$ROOT_DIR/node_modules" ]]; then
    (cd "$ROOT_DIR" && bun install)
  fi

  (cd "$ROOT_DIR" && bun run build)

  (
    cd "$EXAMPLE_DIR"
    bun install
    bun run "$EXAMPLE_BUILD_SCRIPT"
    if [[ ! -d android ]]; then
      bunx cap add android
    fi
    CAPGO_MAESTRO_E2E=1 bunx cap sync android
    cd android
    ./gradlew assembleDebug
  )
fi

if [[ ! -f "$APK_PATH" ]]; then
  echo "Expected Android debug APK at $APK_PATH" >&2
  exit 1
fi

wait_for_device

ANIMATION_SETTINGS=(window_animation_scale transition_animation_scale animator_duration_scale)
ANIMATION_VALUES=()
for setting in "${ANIMATION_SETTINGS[@]}"; do
  # Every read must succeed before anything changes. An unset setting reads as "null"; empty output is a failed read.
  if ! value="$(adb -s "$DEVICE_ID" shell settings get global "$setting" | tr -d '\r')" || [[ -z "$value" ]]; then
    echo "Could not read $setting from $DEVICE_ID; no animation setting was changed." >&2
    exit 1
  fi
  ANIMATION_VALUES+=("$value")
done

restore_animations() {
  local i value
  for i in "${!ANIMATION_SETTINGS[@]}"; do
    value="${ANIMATION_VALUES[$i]}"
    if [[ "$value" == "null" ]]; then
      adb -s "$DEVICE_ID" shell settings delete global "${ANIMATION_SETTINGS[$i]}" >/dev/null 2>&1 || true
    else
      adb -s "$DEVICE_ID" shell settings put global "${ANIMATION_SETTINGS[$i]}" "$value" >/dev/null 2>&1 || true
    fi
  done
}
trap restore_animations EXIT

for setting in "${ANIMATION_SETTINGS[@]}"; do
  adb -s "$DEVICE_ID" shell settings put global "$setting" 0 >/dev/null 2>&1 || true
done
adb -s "$DEVICE_ID" install -r "$APK_PATH"
adb -s "$DEVICE_ID" shell am force-stop "$APP_ID" >/dev/null 2>&1 || true

rm -rf "$RESULTS_DIR"
mkdir -p "$RESULTS_DIR"

MAESTRO_WS="$RESULTS_DIR/maestro-workspace"
rm -rf "$MAESTRO_WS"
mkdir -p "$MAESTRO_WS"
# Stage the selected flow with the files next to it (subflows, scripts). A directory keeps its own config flows.
if [[ -d "$FLOW_PATH" ]]; then
  cp -R "$FLOW_PATH"/. "$MAESTRO_WS/"
  FLOW_LIST="$(awk '/^flows:/ { inside = 1; next } inside && /^[[:space:]]*-/ { print } inside && /^[^[:space:]-]/ { inside = 0 }' "$FLOW_PATH/config.yaml" 2>/dev/null || true)"
  if [[ -z "$FLOW_LIST" ]]; then
    FLOW_LIST="  - background-color-auto.yaml"
  fi
else
  cp -R "$(dirname "$FLOW_PATH")"/. "$MAESTRO_WS/"
  FLOW_LIST="  - $(basename "$FLOW_PATH")"
fi
cat > "$MAESTRO_WS/config.yaml" <<EOF
testOutputDir: $RESULTS_DIR
flows:
$FLOW_LIST
EOF

if [[ "$USE_LOGCAT_E2E" == "1" ]]; then
  echo "CAPGO_MAESTRO_ANDROID_LOGCAT=1 is deprecated; use Maestro flows." >&2
  exit 1
fi

ANDROID_SERIAL="$DEVICE_ID" MAESTRO_CLI_NO_ANALYTICS=1 maestro --device "$DEVICE_ID" test \
  "$MAESTRO_WS" \
  --debug-output "$RESULTS_DIR/artifacts" \
  --flatten-debug-output \
  --format junit \
  --output "$RESULTS_DIR/junit.xml"

export CAPGO_MAESTRO_PLATFORM=android
export CAPGO_MAESTRO_VIEW_MODE="$VIEW_MODE"
if [[ "$VIEW_MODE" == "inline" ]]; then
  # The harness pins the inline viewer to the full width of the bottom half while E2E runs (html.e2e-inline-rect).
  export CAPGO_MAESTRO_VIEWER_RECT="${CAPGO_MAESTRO_VIEWER_RECT:-0,0.5,1,0.45}"
fi
bash "$ROOT_DIR/scripts/maestro/post-maestro-checks.sh" "$RESULTS_DIR"