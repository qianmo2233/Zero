#!/usr/bin/env bash
# Real Folia smoke: loads a self-contained zero-demo bundle (folia-supported: true), runs
# zero-smoke and stops cleanly.
#
# Usage:
#   scripts/folia-smoke.sh                 build the bundle, then start Folia
#   scripts/folia-smoke.sh --bundle-only   build and validate the bundle only (no server/secret)
#
# Environment:
#   FOLIA_JAR            cached Folia server JAR (default: target/folia-smoke/folia.jar)
#   FOLIA_DOWNLOAD_URL   download Folia when FOLIA_JAR is missing
#   FOLIA_SMOKE_DIR      work directory (default: target/folia-smoke)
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

WORK="${FOLIA_SMOKE_DIR:-$ROOT/target/folia-smoke}"
SERVER_JAR="${FOLIA_JAR:-$WORK/folia.jar}"
LOG="$WORK/folia.log"
mkdir -p "$WORK"

if [ ! -f "$SERVER_JAR" ]; then
    if [ -z "${FOLIA_DOWNLOAD_URL:-}" ]; then
        echo "No Folia server JAR at $SERVER_JAR and FOLIA_DOWNLOAD_URL is not set." >&2
        echo "Place a Folia 26.3 JAR at FOLIA_JAR or set FOLIA_DOWNLOAD_URL." >&2
        echo "Run '$0 --bundle-only' to validate the smoke bundle without a server." >&2
        exit 1
    fi
    echo "[smoke] downloading Folia from FOLIA_DOWNLOAD_URL" >&2
    curl --fail --location --retry 3 "$FOLIA_DOWNLOAD_URL" --output "$SERVER_JAR"
fi
[ -s "$SERVER_JAR" ] || { echo "[smoke] Folia server JAR is empty: $SERVER_JAR" >&2; exit 1; }

smoke_run_server "Folia" "$SERVER_JAR" "$WORK" "$LOG"
