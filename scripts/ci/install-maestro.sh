#!/usr/bin/env bash

set -euo pipefail

MAESTRO_VERSION="${MAESTRO_VERSION:-cli-2.4.0}"
BASE_URL="https://github.com/mobile-dev-inc/Maestro/releases/download/${MAESTRO_VERSION}"
TMP_DIR="$(mktemp -d)"
# ~/.maestro also holds the user's own Maestro install, settings and test results. This script only ever writes to
# (and replaces) its own versioned directory in there.
INSTALL_DIR="$HOME/.maestro/capgo/$MAESTRO_VERSION"
MAESTRO_VERSION_FILE="$INSTALL_DIR/.capgo-maestro-version"
trap 'rm -rf "$TMP_DIR"' EXIT

if [[ ! "$MAESTRO_VERSION" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]]; then
  echo "Invalid MAESTRO_VERSION: $MAESTRO_VERSION" >&2
  exit 1
fi

publish_path() {
  if [[ -n "${GITHUB_PATH:-}" ]]; then
    echo "$INSTALL_DIR/bin" >> "$GITHUB_PATH"
  else
    echo "Maestro ${MAESTRO_VERSION} is in $INSTALL_DIR. Add it to PATH: export PATH=\"$INSTALL_DIR/bin:\$PATH\""
  fi
}

if [[ -x "$INSTALL_DIR/bin/maestro" && -d "$INSTALL_DIR/lib" && -f "$MAESTRO_VERSION_FILE" ]] &&
  [[ "$(cat "$MAESTRO_VERSION_FILE")" == "$MAESTRO_VERSION" ]]; then
  publish_path
  exit 0
fi

download_maestro_asset() {
  local asset_name="$1"
  local output_path="$2"
  local downloaded_path="$TMP_DIR/$asset_name"

  if command -v gh >/dev/null 2>&1 && [[ -n "${GH_TOKEN:-${GITHUB_TOKEN:-}}" ]]; then
    if gh release download "$MAESTRO_VERSION" --repo mobile-dev-inc/Maestro --pattern "$asset_name" --dir "$TMP_DIR" --clobber; then
      if [[ "$downloaded_path" != "$output_path" ]]; then
        mv "$downloaded_path" "$output_path"
      fi
      return 0
    fi

    echo "Authenticated Maestro release download failed for ${asset_name}; falling back to direct curl." >&2
  fi

  curl --retry 5 --retry-all-errors --retry-delay 5 -fsSL \
    -o "$output_path" \
    "${BASE_URL}/${asset_name}"
}

download_maestro_asset maestro.zip "$TMP_DIR/maestro.zip"
download_maestro_asset checksums_sha256.txt "$TMP_DIR/checksums_sha256.txt"

(
  cd "$TMP_DIR"
  if command -v sha256sum >/dev/null 2>&1; then
    grep ' maestro.zip$' checksums_sha256.txt | sha256sum -c -
  else
    grep ' maestro.zip$' checksums_sha256.txt | shasum -a 256 -c -
  fi
)

unzip -q "$TMP_DIR/maestro.zip" -d "$TMP_DIR/maestro"
INSTALL_PATH="$(find "$TMP_DIR/maestro" -type f -name maestro | head -n 1)"
if [[ -z "$INSTALL_PATH" ]]; then
  echo "Unable to locate Maestro binary after extracting ${MAESTRO_VERSION}" >&2
  exit 1
fi

INSTALL_ROOT="$(dirname "$(dirname "$INSTALL_PATH")")"
if [[ ! -d "$INSTALL_ROOT/lib" ]]; then
  echo "Incomplete Maestro distribution for ${MAESTRO_VERSION}" >&2
  exit 1
fi

rm -rf "$INSTALL_DIR"
mkdir -p "$INSTALL_DIR"
cp -R "$INSTALL_ROOT"/. "$INSTALL_DIR/"
chmod 0755 "$INSTALL_DIR/bin/maestro"
# Written last, so an interrupted copy is never mistaken for a complete install.
printf '%s\n' "$MAESTRO_VERSION" > "$MAESTRO_VERSION_FILE"
publish_path
