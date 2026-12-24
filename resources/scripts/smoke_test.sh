#!/usr/bin/env bash
set -euo pipefail

printf 'ARG1=%s ARG2=%s\n' "${1:-}" "${2:-}"

URL="${1:?Usage: smoke_test.sh <url> <expected_regex> [max_attempts] [sleep_seconds]}"

if [ -n "${SMOKE_PATTERN_B64:-}" ]; then
  EXPECTED_REGEX="$(printf '%s' "$SMOKE_PATTERN_B64" | base64 -d)"
  MAX_ATTEMPTS="${2:-10}"
  SLEEP_SECONDS="${3:-2}"
else
  EXPECTED_REGEX="${2:?Usage: smoke_test.sh <url> <expected_regex> [max_attempts] [sleep_seconds]}"
  MAX_ATTEMPTS="${3:-10}"
  SLEEP_SECONDS="${4:-2}"
fi

for i in $(seq 1 "$MAX_ATTEMPTS"); do
  echo "Smoke test attempt ${i}/${MAX_ATTEMPTS}..."
  if BODY=$(curl --fail --silent --show-error --connect-timeout 2 --max-time 5 "$URL"); then
    if printf '%s\n' "$BODY" | grep -Eq "$EXPECTED_REGEX"; then
      echo "Smoke test passed on attempt ${i}/${MAX_ATTEMPTS}."
      exit 0
    fi
    BODY_PREVIEW=$(printf '%s' "$BODY" | tr '\n' ' ' | cut -c1-200)
    echo "Endpoint responded, but expected pattern was not found. Body preview: ${BODY_PREVIEW}"

  else
    echo "Endpoint request failed; will retry if attempts remain."
  fi

  if [ "$i" -lt "$MAX_ATTEMPTS" ]; then
    sleep "$SLEEP_SECONDS"
  fi
done

echo "Smoke test failed after ${MAX_ATTEMPTS} attempts."
exit 1