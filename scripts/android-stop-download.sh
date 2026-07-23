#!/usr/bin/env bash
set -Eeuo pipefail

state=/tmp/local-llm-apk-session.current
[[ -f "$state" ]] || { printf 'No active APK download session.\n'; exit 0; }
session=$(<"$state")
if [[ "$session" != /tmp/local-llm-apk-session.* ]]; then
  printf 'Refusing unexpected session path.\n' >&2
  exit 1
fi

for name in tunnel server; do
  if [[ -f "$session/$name.pid" ]]; then
    pid=$(<"$session/$name.pid")
    kill "$pid" 2>/dev/null || true
  fi
done
rm -rf -- "$session"
rm -f -- "$state"
printf 'APK download session stopped.\n'
