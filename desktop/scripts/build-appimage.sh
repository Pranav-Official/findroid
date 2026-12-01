#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
desktop_dir="$(cd "$script_dir/.." && pwd)"
arch="$(uname -m)"

find_plugins_dir() {
  if [[ -n "${GSTREAMER_PLUGINS_DIR:-}" && -d "${GSTREAMER_PLUGINS_DIR}" ]]; then
    printf '%s\n' "${GSTREAMER_PLUGINS_DIR}"
    return 0
  fi
  for candidate in \
    "/usr/lib/${arch}-linux-gnu/gstreamer-1.0" \
    "/usr/lib/gstreamer-1.0" \
    "/usr/lib64/gstreamer-1.0"; do
    if [[ -d "$candidate" ]]; then
      printf '%s\n' "$candidate"
      return 0
    fi
  done
  return 1
}

find_helpers_dir() {
  if [[ -n "${GSTREAMER_HELPERS_DIR:-}" && -x "${GSTREAMER_HELPERS_DIR}/gst-plugin-scanner" ]]; then
    printf '%s\n' "${GSTREAMER_HELPERS_DIR}"
    return 0
  fi
  for candidate in \
    "/usr/lib/${arch}-linux-gnu/gstreamer1.0/gstreamer-1.0" \
    "/usr/libexec/gstreamer-1.0" \
    "/usr/lib/gstreamer-1.0" \
    "/usr/lib64/gstreamer-1.0"; do
    if [[ -x "${candidate}/gst-plugin-scanner" ]]; then
      printf '%s\n' "$candidate"
      return 0
    fi
  done
  return 1
}

if ! command -v patchelf >/dev/null 2>&1; then
  echo "Error: patchelf is required to bundle GStreamer plugins into the AppImage." >&2
  exit 1
fi

host_plugins_dir="$(find_plugins_dir)" || {
  echo "Error: could not locate GStreamer 1.0 plugins directory." >&2
  exit 1
}
host_helpers_dir="$(find_helpers_dir)" || {
  echo "Error: could not locate gst-plugin-scanner helper binary." >&2
  exit 1
}

staging_dir="$(mktemp -d "${TMPDIR:-/tmp}/findroid-gst-stage.XXXXXX")"
cleanup() {
  rm -rf "$staging_dir"
}
trap cleanup EXIT

mkdir -p "$staging_dir/plugins" "$staging_dir/helpers"

# Bundle only actual GStreamer .so plugins and exclude libgstpython.so:
# AppRun sets PYTHONHOME into APPDIR without a Python stdlib, so loading
# libgstpython.so aborts the scanner or WebKitWebProcess with ModuleNotFoundError.
for plugin in "$host_plugins_dir"/*.so; do
  [[ -f "$plugin" ]] || continue
  base="$(basename "$plugin")"
  case "$base" in
    libgstpython.so) continue ;;
  esac
  cp -L "$plugin" "$staging_dir/plugins/$base"
done

for helper in gst-plugin-scanner gst-ptp-helper; do
  if [[ -f "$host_helpers_dir/$helper" ]]; then
    cp -L "$host_helpers_dir/$helper" "$staging_dir/helpers/$helper"
  fi
done

if [[ ! -f "$staging_dir/helpers/gst-plugin-scanner" ]]; then
  echo "Error: staged gst-plugin-scanner missing from $staging_dir/helpers" >&2
  exit 1
fi

export GSTREAMER_PLUGINS_DIR="$staging_dir/plugins"
export GSTREAMER_HELPERS_DIR="$staging_dir/helpers"
export NO_STRIP="${NO_STRIP:-true}"
export APPIMAGE_EXTRACT_AND_RUN="${APPIMAGE_EXTRACT_AND_RUN:-1}"

cd "$desktop_dir"
npx tauri build --bundles appimage "$@"

appdir="$desktop_dir/src-tauri/target/release/bundle/appimage/Findroid.AppDir"
if [[ ! -f "$appdir/usr/lib/gstreamer1.0/gstreamer-1.0/gst-plugin-scanner" ]]; then
  echo "Error: bundled AppDir is missing usr/lib/gstreamer1.0/gstreamer-1.0/gst-plugin-scanner" >&2
  exit 1
fi
if [[ -e "$appdir/usr/lib/gstreamer-1.0/libgstpython.so" ]]; then
  echo "Error: bundled AppDir unexpectedly contains libgstpython.so" >&2
  exit 1
fi

echo "Verified AppImage GStreamer bundle in $appdir"
