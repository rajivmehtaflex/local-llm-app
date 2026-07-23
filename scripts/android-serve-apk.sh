#!/usr/bin/env bash
set -Eeuo pipefail

HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
source "$HERE/lib/common.sh"

input=${1:-}
[[ -n "$input" ]] || die "usage: android-serve-apk.sh /path/to/apk-or-artifact-dir"
require_cmd cloudflared
require_cmd qrencode
require_cmd python3
require_cmd sha256sum
[[ -f "$input" || -d "$input" ]] || die "APK path does not exist: $input"

apk=$(if [[ -f "$input" ]]; then printf '%s\n' "$input"; else find "$input" -maxdepth 1 -type f -name '*.apk' -print | sort | tail -1; fi)
[[ -n "$apk" ]] || die 'no APK found'

session=$(mktemp -d "${TMPDIR:-/tmp}/local-llm-apk-session.XXXXXX")
session_ready=0
cleanup() {
  if [[ "$session_ready" == 0 ]]; then
    if [[ -f "$session/server.pid" ]]; then
      kill "$(cat "$session/server.pid")" 2>/dev/null || true
    fi
    if [[ -f "$session/tunnel.pid" ]]; then
      kill "$(cat "$session/tunnel.pid")" 2>/dev/null || true
    fi
    rm -rf -- "$session"
  fi
}
trap cleanup EXIT

mkdir "$session/www"
cp -- "$apk" "$session/www/$(basename "$apk")"
sha=$(sha256sum "$apk" | awk '{print $1}')
printf '%s  %s\n' "$sha" "$(basename "$apk")" > "$session/www/SHA256SUMS"
printf '%s\n' '<!doctype html><meta name="viewport" content="width=device-width"><title>Local LLM APK</title>' > "$session/www/index.html"
printf '<h1>Local LLM APK</h1><p><a href="%s">Download APK</a></p><p>SHA-256: <code>%s</code></p>\n' \
  "$(basename "$apk")" "$sha" >> "$session/www/index.html"

port=${ANDROID_DOWNLOAD_PORT:-8765}
nohup python3 -m http.server "$port" --bind 127.0.0.1 --directory "$session/www" \
  > "$session/server.log" 2>&1 < /dev/null &
server_pid=$!
printf '%s\n' "$server_pid" > "$session/server.pid"
sleep 1
if ! kill -0 "$server_pid" 2>/dev/null; then
  sed -n '1,120p' "$session/server.log" >&2
  die "local APK server failed to start on port $port"
fi
nohup cloudflared tunnel --no-autoupdate --url "http://127.0.0.1:$port" \
  > "$session/tunnel.log" 2>&1 < /dev/null &
printf '%s\n' "$!" > "$session/tunnel.pid"

url=''
for _ in {1..30}; do
  url=$(rg -o 'https://[a-z0-9-]+\.trycloudflare\.com' "$session/tunnel.log" 2>/dev/null | head -1 || true)
  [[ -n "$url" ]] && break
  sleep 1
done
[[ -n "$url" ]] || { sed -n '1,120p' "$session/tunnel.log" >&2; die 'Cloudflare Quick Tunnel URL did not appear'; }

qrencode -o "$session/apk-qr.png" "$url/"
printf '%s\n' "$url/" > "$session/url.txt"
printf '\nDownload URL: %s/\nQR image: %s\nSHA-256: %s\n\n' "$url" "$session/apk-qr.png" "$sha"
qrencode -t ANSIUTF8 "$url/"
printf 'Stop with: %s/android-stop-download.sh\n' "$HERE"
printf '%s\n' "$session" > /tmp/local-llm-apk-session.current
session_ready=1
