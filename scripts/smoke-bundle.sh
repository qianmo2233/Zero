#!/usr/bin/env bash
# Builds and validates the self-contained smoke plugin without starting a server.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/smoke-common.sh
source "$SCRIPT_DIR/smoke-common.sh"
ROOT="$(smoke_root)"

smoke_bundle_only
