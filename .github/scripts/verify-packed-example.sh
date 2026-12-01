#!/usr/bin/env bash
set -euo pipefail

platform="${1:-}"
case "$platform" in
  android | ios | web) ;;
  *)
    echo "Usage: $0 <android|ios|web>"
    exit 1
    ;;
esac

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp_root="${RUNNER_TEMP:-$(mktemp -d)}"

# shellcheck source=pack-plugin-example.sh
source "$repo_root/.github/scripts/pack-plugin-example.sh"
pack_plugin_example_app "$repo_root" "$tmp_root"

bun run build

case "$platform" in
  android)
    if [ ! -d android ]; then
      bunx cap add android
    fi
    bunx cap sync android
    # Capacitor 9 / AGP 9: the throwaway app must not share the plugin's Android namespace (android.uniquePackageNames),
    # and the Capacitor 9 app template (release minifyEnabled true, no shrinkResources) makes AGP 9.4 lint crash
    # in its SARIF reporter on NotShrinkingResources. Fix both in the generated app before building it.
    app_gradle=android/app/build.gradle
    plugin_ns="$(grep -oE 'namespace[[:space:]]*=?[[:space:]]*"[^"]+"' "$repo_root/android/build.gradle" | head -1 | sed -E 's/.*"([^"]+)"/\1/' || true)"
    app_ns="$(grep -oE 'namespace[[:space:]]*=?[[:space:]]*"[^"]+"' "$app_gradle" | head -1 | sed -E 's/.*"([^"]+)"/\1/' || true)"
    if [ -n "$plugin_ns" ] && [ "$plugin_ns" = "$app_ns" ]; then
      sed -i -E "s/namespace[[:space:]]*=?[[:space:]]*\"$app_ns\"/namespace = \"$app_ns.example\"/" "$app_gradle"
      sed -i "s/android:name=\"\.MainActivity\"/android:name=\"$app_ns.MainActivity\"/" android/app/src/main/AndroidManifest.xml
    fi
    if grep -q 'minifyEnabled true' "$app_gradle" && ! grep -q 'shrinkResources' "$app_gradle"; then
      sed -i -E 's/^([[:space:]]*)minifyEnabled true$/&\n\1shrinkResources true/' "$app_gradle"
    fi
    cd android
    ./gradlew build test
    ;;
  ios)
    if [ ! -d ios ]; then
      bunx cap add ios
    fi
    bunx cap sync ios
    xcodebuild -project ios/App/App.xcodeproj -scheme App -destination generic/platform=iOS CODE_SIGNING_ALLOWED=NO
    ;;
  web)
    ;;
esac
