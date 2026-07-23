#!/usr/bin/env bash
set -Eeuo pipefail

HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
source "$HERE/lib/common.sh"

PROJECT=${1:-}
[[ -n "$PROJECT" ]] || die "usage: android-preflight.sh /path/to/android-project"
PROJECT=$(cd "$PROJECT" 2>/dev/null && pwd -P) || die "project does not exist: $1"

[[ -f "$PROJECT/gradlew" ]] || die "Gradle Wrapper missing: $PROJECT/gradlew"
[[ -x "$PROJECT/gradlew" ]] || die "Gradle Wrapper is not executable; run chmod +x gradlew"

module=$(detect_module "$PROJECT")
[[ -n "$module" ]] || die "could not detect an Android module; set ANDROID_MODULE"
variant=$(detect_variant)
compile_sdk=${ANDROID_COMPILE_SDK:-$(first_number_after 'compileSdk(Version)?' "$PROJECT")}
compile_sdk=${compile_sdk:-36}
compile_sdk_minor=${ANDROID_COMPILE_SDK_MINOR:-36.1}
target_sdk=${ANDROID_TARGET_SDK:-$(first_number_after 'targetSdk(Version)?' "$PROJECT")}
application_id=$(first_quoted_value 'applicationId' "$PROJECT")
namespace=$(first_quoted_value 'namespace' "$PROJECT")
version_name=$(first_quoted_value 'versionName' "$PROJECT")
version_code=$(first_number_after 'versionCode' "$PROJECT")
wrapper_url=$(rg --no-filename '^distributionUrl=' "$PROJECT/gradle/wrapper/gradle-wrapper.properties" 2>/dev/null | cut -d= -f2- || true)
wrapper_url=${wrapper_url//\\:/:}
min_target=${ANDROID_MIN_TARGET_SDK:-36}

printf 'project=%s\nmodule=%s\nvariant=%s\napplication_id=%s\nnamespace=%s\nversion_name=%s\nversion_code=%s\ncompile_sdk=%s\ncompile_sdk_minor=%s\ntarget_sdk=%s\nwrapper=%s\n' \
  "$PROJECT" "$module" "$variant" "${application_id:-unknown}" "${namespace:-unknown}" \
  "${version_name:-unknown}" "${version_code:-unknown}" "${compile_sdk:-unknown}" \
  "${compile_sdk_minor:-unknown}" "${target_sdk:-unknown}" "${wrapper_url:-unknown}"

[[ -n "$target_sdk" ]] || die "targetSdk was not detected; set it explicitly in the Android module"
if (( target_sdk < min_target )); then
  die "targetSdk $target_sdk is below required minimum $min_target"
fi

if [[ "${ANDROID_PREFLIGHT_SKIP_SDK:-0}" != 1 ]]; then
  sdk_root=$(resolve_sdk_root "$PROJECT")
  [[ -n "$sdk_root" && -d "$sdk_root" ]] || die 'Android SDK root not found; set ANDROID_SDK_ROOT'
  sdkmanager="$sdk_root/cmdline-tools/latest/bin/sdkmanager"
  [[ -x "$sdkmanager" ]] || sdkmanager=$(command -v sdkmanager 2>/dev/null || true)
  [[ -n "$sdkmanager" ]] || die 'required command not found: sdkmanager'

  compile_sdk=${compile_sdk:-36}
  [[ -d "$sdk_root/platforms/android-$compile_sdk" ]] \
    || die "Android SDK platform missing: platforms;android-$compile_sdk"
  [[ -d "$sdk_root/platforms/android-$compile_sdk_minor" ]] \
    || die "Android SDK minor platform missing: platforms;android-$compile_sdk_minor"
  [[ -d "$sdk_root/platforms/android-$target_sdk" ]] \
    || die "Android SDK platform missing: platforms;android-$target_sdk"
  build_tools_version=${ANDROID_BUILD_TOOLS_VERSION:-36.0.0}
  [[ -d "$sdk_root/build-tools/$build_tools_version" ]] \
    || die "Android SDK Build Tools missing: build-tools;$build_tools_version"
else
  log 'SDK checks skipped (ANDROID_PREFLIGHT_SKIP_SDK=1)'
fi

java_bin=''
if [[ -n "${ANDROID_JAVA_HOME:-}" ]]; then
  java_bin="$ANDROID_JAVA_HOME/bin/java"
elif [[ -n "${JAVA_HOME_17:-}" ]]; then
  java_bin="$JAVA_HOME_17/bin/java"
elif [[ -n "${JAVA_HOME:-}" ]]; then
  java_bin="$JAVA_HOME/bin/java"
else
  java_bin=$(command -v java 2>/dev/null || true)
fi
[[ -x "$java_bin" ]] || die 'Java executable not found; set ANDROID_JAVA_HOME'
java_major=$(
  "$java_bin" -version 2>&1 \
    | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' \
    | head -1
)
[[ -n "$java_major" ]] || die 'could not determine Java version'
(( java_major >= 17 )) || die "Java 17 or newer is required; found Java $java_major"

if [[ "${ANDROID_REQUIRE_SIGNING:-0}" == 1 ]]; then
  [[ -n "${ANDROID_KEYSTORE_PATH:-}" ]] || die 'ANDROID_KEYSTORE_PATH is required'
  [[ -r "$ANDROID_KEYSTORE_PATH" ]] || die "keystore is not readable: $ANDROID_KEYSTORE_PATH"
  [[ -n "${ANDROID_KEYSTORE_PASSWORD:-}" ]] || die 'ANDROID_KEYSTORE_PASSWORD is required'
  [[ -n "${ANDROID_KEY_ALIAS:-}" ]] || die 'ANDROID_KEY_ALIAS is required'
  [[ -n "${ANDROID_KEY_PASSWORD:-}" ]] || die 'ANDROID_KEY_PASSWORD is required'
fi

log 'preflight passed'
