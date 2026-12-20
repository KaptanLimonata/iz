#!/bin/bash
# The only way to take, release or inspect local/heavy.lock so that heavy jobs (full builds, emulator tests) do not run at the same time.
#
#   tools/heavy_lock.sh acquire <owner> [wait_seconds]   -> prints a one-time token on stdout, exit 0
#                                                          (waits while the lock is held; wait_seconds default 7200, 0 = try once)
#   tools/heavy_lock.sh release <owner> <token>          -> removes the lock only if owner AND token match, else exit 3
#   tools/heavy_lock.sh status                           -> prints the lock line or "free"
#   tools/heavy_lock.sh stale                            -> removes the lock only if its recorded pid is no longer alive
#
# Lock file line: "<owner> <token> <pid> <HH:MM>". The first word stays the owner name, as before.
# A token is issued per acquire, so two runs under the same owner name cannot release each other's lock.
# Typical use inside a script:
#   TOKEN=$(bash "$ROOT/tools/heavy_lock.sh" acquire developer) || exit 1
#   trap 'bash "$ROOT/tools/heavy_lock.sh" release developer "$TOKEN"' EXIT

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOCK="$ROOT/local/heavy.lock"
mkdir -p "$ROOT/local"

cmd="$1"
case "$cmd" in
  acquire)
    owner="$2"; wait="${3:-7200}"
    [ -z "$owner" ] && { echo "usage: acquire <owner> [wait_seconds]" >&2; exit 2; }
    token="$(date +%s%N)$RANDOM$RANDOM"
    waited=0
    while true; do
      # noclobber makes the create atomic: it fails if the file already exists
      if ( set -C; echo "$owner $token $PPID $(date +%H:%M)" > "$LOCK" ) 2>/dev/null; then
        echo "$token"; exit 0
      fi
      [ "$waited" -ge "$wait" ] && { echo "lock busy: $(cat "$LOCK" 2>/dev/null)" >&2; exit 1; }
      sleep 15; waited=$((waited + 15))
    done ;;
  release)
    owner="$2"; token="$3"
    [ -z "$owner" ] || [ -z "$token" ] && { echo "usage: release <owner> <token>" >&2; exit 2; }
    [ -f "$LOCK" ] || { echo "lock already free" >&2; exit 0; }
    read -r l_owner l_token _ < "$LOCK"
    if [ "$l_owner" = "$owner" ] && [ "$l_token" = "$token" ]; then
      rm -f "$LOCK"; exit 0
    fi
    echo "refused: lock is '$(cat "$LOCK")', not yours (owner=$owner)" >&2; exit 3 ;;
  status)
    if [ -f "$LOCK" ]; then cat "$LOCK"; else echo "free"; fi ;;
  stale)
    [ -f "$LOCK" ] || { echo "free"; exit 0; }
    read -r _ _ l_pid _ < "$LOCK"
    if ! [[ "$l_pid" =~ ^[0-9]+$ ]]; then
      echo "old-format lock without a pid, cannot tell if it is stale; its owner releases it: $(cat "$LOCK")" >&2; exit 3
    fi
    if kill -0 "$l_pid" 2>/dev/null; then
      echo "held by a live process: $(cat "$LOCK")" >&2; exit 3
    fi
    echo "removing stale lock: $(cat "$LOCK")"; rm -f "$LOCK" ;;
  *)
    echo "usage: heavy_lock.sh acquire|release|status|stale" >&2; exit 2 ;;
esac
