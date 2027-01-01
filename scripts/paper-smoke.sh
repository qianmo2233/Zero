#!/usr/bin/env bash
# Real Paper smoke: loads a self-contained zero-demo bundle, runs zero-smoke and stops cleanly.
#
# Usage:
#   scripts/paper-smoke.sh                 build the bundle, then start Paper
#   scripts/paper-smoke.sh --bundle-only   build and validate the bundle only (no server/secret)
#
# Environment:
#   PAPER_JAR            cached Paper server JAR (default: target/paper-smoke/paper.jar)
#   PAPER_DOWNLOAD_URL   download Paper when PAPER_JAR is missing
#   PAPER_SMOKE_DIR      work directory (default: target/paper-smoke)
#   SMOKE_REBUILD=1      rebuild the library and demo before assembling the bundle
#   SMOKE_READY_TIMEOUT  seconds to wait for the Done ( marker (default: 240)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/smoke-common.sh
source "$SCRIPT_DIR/smoke-common.sh"
ROOT="$(smoke_root)"

MODE="server"
case "${1:-}" in
    --bundle-only) MODE="bundle" ;;
    "") ;;
    *)
        echo "Usage: $0 [--bundle-only]" >&2
        exit 2
        ;;
esac

if [ "$MODE" = "bundle" ]; then
    smoke_bundle_only
    exit 0
fi

WORK="${PAPER_SMOKE_DIR:-$ROOT/target/paper-smoke}"
SERVER_JAR="${PAPER_JAR:-$WORK/paper.jar}"
LOG="$WORK/paper.log"
mkdir -p "$WORK"

if [ ! -f "$SERVER_JAR" ]; then
    if [ -z "${PAPER_DOWNLOAD_URL:-}" ]; then
        echo "No Paper server JAR at $SERVER_JAR and PAPER_DOWNLOAD_URL is not set." >&2
        echo "Place a Paper 26.3 JAR at PAPER_JAR or set PAPER_DOWNLOAD_URL." >&2
        echo "Run '$0 --bundle-only' to validate the smoke bundle without a server." >&2
        exit 1
    fi
    echo "[smoke] downloading Paper from PAPER_DOWNLOAD_URL" >&2
    curl --fail --location --retry 3 "$PAPER_DOWNLOAD_URL" --output "$SERVER_JAR"
fi
[ -s "$SERVER_JAR" ] || { echo "[smoke] Paper server JAR is empty: $SERVER_JAR" >&2; exit 1; }

smoke_run_server "Paper" "$SERVER_JAR" "$WORK" "$LOG"
