#!/usr/bin/env bash
set -Eeuo pipefail

HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
source "$HERE/lib/common.sh"

PROJECT=${1:-}
[[ -n "$PROJECT" ]] || die "usage: android-build-release.sh /path/to/android-project"
PROJECT=$(cd "$PROJECT" 2>/dev/null && pwd -P) || die "project does not exist: $1"

if [[ -n "${ANDROID_JAVA_HOME:-}" ]]; then
  export JAVA_HOME="$ANDROID_JAVA_HOME"
fi

export ANDROID_REQUIRE_SIGNING=1
preflight_output=$("$HERE/android-preflight.sh" "$PROJECT")
printf '%s\n' "$preflight_output"

require_cmd sha256sum
sdk_root=$(resolve_sdk_root "$PROJECT")
apksigner=$(sdk_tool "$sdk_root" apksigner)
zipalign=$(sdk_tool "$sdk_root" zipalign)
[[ -n "$apksigner" && -x "$apksigner" ]] || die 'apksigner not found; install Android Build Tools'
[[ -n "$zipalign" && -x "$zipalign" ]] || die 'zipalign not found; install Android Build Tools'

module=$(detect_module "$PROJECT")
variant=$(detect_variant)
variant_task=$(capitalize "$variant")
task_prefix=''
[[ "$module" == . || -z "$module" ]] || task_prefix=":$module:"

gradle_args=(--no-daemon --stacktrace \
  "${task_prefix}testDebugUnitTest" \
  "${task_prefix}lint${variant_task}" \
  "${task_prefix}assemble${variant_task}")
log "running Gradle tasks: ${gradle_args[*]}"
(
  cd "$PROJECT"
  ./gradlew "${gradle_args[@]}"
)

apk_dir="$PROJECT/$module/build/outputs/apk/$variant"
apk=$(find "$apk_dir" -maxdepth 1 -type f -name '*.apk' -print 2>/dev/null | sort | tail -1)
[[ -n "$apk" ]] || die 'release APK was not produced'

"$apksigner" verify --verbose --print-certs "$apk"
"$zipalign" -c -v 4 "$apk" >/dev/null

application_id=$(first_quoted_value 'applicationId' "$PROJECT")
version_name=$(first_quoted_value 'versionName' "$PROJECT")
version_code=$(first_number_after 'versionCode' "$PROJECT")
[[ -n "$application_id" ]] || die 'applicationId was not detected'
[[ -n "$version_name" ]] || die 'versionName was not detected'
[[ -n "$version_code" ]] || die 'versionCode was not detected'

artifact_root=${ANDROID_ARTIFACT_ROOT:-$PROJECT/build/artifacts}
revision=$(git_revision "$PROJECT")
out="$artifact_root/${application_id}-${version_name}-${revision}"
install -d -m 0750 "$out"
cp -- "$apk" "$out/$(basename "$apk")"
printf 'application_id=%s\nversion_name=%s\nversion_code=%s\ngit_revision=%s\n' \
  "$application_id" "$version_name" "$version_code" "$revision" > "$out/build-info.txt"
(cd "$out" && sha256sum -- *.apk > SHA256SUMS)
chmod 0640 "$out"/*

printf 'artifact_dir=%s\napk=%s/%s\nchecksums=%s/SHA256SUMS\n' \
  "$out" "$out" "$(basename "$apk")" "$out"
