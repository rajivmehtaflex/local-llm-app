#!/usr/bin/env bash
set -Eeuo pipefail

log() {
  printf '[android-pipeline] %s\n' "$*"
}

die() {
  printf '[android-pipeline] ERROR: %s\n' "$*" >&2
  exit 1
}

require_cmd() {
  command -v "$1" >/dev/null 2>&1 || die "required command not found: $1"
}

project_file_list() {
  find "$1" -maxdepth 4 -type f \( -name '*.gradle' -o -name '*.gradle.kts' -o -name 'gradle.properties' \) -print
}

first_number_after() {
  local key=$1
  local project=$2
  project_file_list "$project" \
    | xargs -r rg --no-filename -o "${key}[[:space:]]*(=|:)?[[:space:]]*[0-9]+" 2>/dev/null \
    | rg -o '[0-9]+' \
    | head -1 || true
}

first_quoted_value() {
  local key=$1
  local project=$2
  project_file_list "$project" \
    | xargs -r rg --no-filename -o "${key}[[:space:]]*(=)?[[:space:]]*[\"'][^\"']+[\"']" 2>/dev/null \
    | sed -E "s/^.*${key}[[:space:]]*(=)?[[:space:]]*[\"']([^\"']+)[\"'].*$/\2/" \
    | head -1 || true
}

detect_module() {
  local project=${1:?project required}
  if [[ -n "${ANDROID_MODULE:-}" ]]; then
    printf '%s\n' "${ANDROID_MODULE#:/}"
  elif [[ -d "$project/app" ]]; then
    printf 'app\n'
  else
    find "$project" -mindepth 2 -maxdepth 2 -type f -name 'build.gradle*' -printf '%h\n' \
      | sed "s#^$project/##" \
      | head -1
  fi
}

detect_variant() {
  printf '%s\n' "${ANDROID_VARIANT:-release}"
}

capitalize() {
  printf '%s' "$1" | awk '{print toupper(substr($0,1,1)) substr($0,2)}'
}

git_revision() {
  git -C "$1" rev-parse --short=12 HEAD 2>/dev/null || printf 'nogit\n'
}

resolve_sdk_root() {
  if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
    printf '%s\n' "$ANDROID_SDK_ROOT"
  elif [[ -n "${ANDROID_HOME:-}" ]]; then
    printf '%s\n' "$ANDROID_HOME"
  elif [[ -f "$1/local.properties" ]]; then
    sed -n 's/^sdk\.dir=//p' "$1/local.properties" | head -1
  else
    printf '%s\n' ''
  fi
}

sdk_tool() {
  local sdk_root=$1
  local tool=$2
  local build_tools_version=${ANDROID_BUILD_TOOLS_VERSION:-36.0.0}
  local candidate="$sdk_root/build-tools/$build_tools_version/$tool"
  if [[ -x "$candidate" ]]; then
    printf '%s\n' "$candidate"
  else
    command -v "$tool" 2>/dev/null || true
  fi
}
