#!/usr/bin/env bash
set -Eeuo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
PREFLIGHT="$ROOT/scripts/android-preflight.sh"

fail() {
  printf 'FAIL: %s\n' "$*" >&2
  exit 1
}

assert_contains() {
  local haystack=$1
  local needle=$2
  [[ "$haystack" == *"$needle"* ]] || fail "expected output to contain: $needle\n$haystack"
}

assert_status() {
  local expected=$1
  shift
  set +e
  "$@"
  local actual=$?
  set -e
  [[ "$actual" -eq "$expected" ]] || fail "expected status $expected, got $actual"
}

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

[[ -x "$PREFLIGHT" ]] || fail "preflight command is missing or not executable"

mkdir -p "$tmp/project/app" "$tmp/project/gradle/wrapper"
cat > "$tmp/project/gradlew" <<'EOF'
#!/usr/bin/env bash
exit 0
EOF
chmod +x "$tmp/project/gradlew"
cat > "$tmp/project/app/build.gradle" <<'EOF'
plugins { id 'com.android.application' version '9.1.1' }
android {
  namespace = "com.example.app"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.example.app"
    minSdk = 24
    targetSdk = 36
    versionCode = 7
    versionName = "7.0"
  }
}
EOF
cat > "$tmp/project/gradle/wrapper/gradle-wrapper.properties" <<'EOF'
distributionUrl=https\://services.gradle.org/distributions/gradle-9.4.0-bin.zip
EOF

output=$(ANDROID_PREFLIGHT_SKIP_SDK=1 "$PREFLIGHT" "$tmp/project")
assert_contains "$output" 'module=app'
assert_contains "$output" 'application_id=com.example.app'
assert_contains "$output" 'version_name=7.0'
assert_contains "$output" 'version_code=7'
assert_contains "$output" 'target_sdk=36'
assert_contains "$output" 'wrapper=https://services.gradle.org/distributions/gradle-9.4.0-bin.zip'

sed -i 's/targetSdk = 36/targetSdk = 35/' "$tmp/project/app/build.gradle"
if ANDROID_PREFLIGHT_SKIP_SDK=1 "$PREFLIGHT" "$tmp/project" >/dev/null 2>&1; then
  fail 'target API gate unexpectedly passed for API 35'
fi
ANDROID_MIN_TARGET_SDK=35 ANDROID_PREFLIGHT_SKIP_SDK=1 "$PREFLIGHT" "$tmp/project" >/dev/null

sed -i 's/targetSdk = 35/targetSdk = 36/' "$tmp/project/app/build.gradle"
assert_status 1 env ANDROID_PREFLIGHT_SKIP_SDK=1 ANDROID_REQUIRE_SIGNING=1 "$PREFLIGHT" "$tmp/project"

for script in "$ROOT"/scripts/*.sh; do
  bash -n "$script"
done

printf 'test_pipeline.sh: all checks passed\n'
