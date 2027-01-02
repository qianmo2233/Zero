# Shared implementation for scripts/paper-smoke.sh and scripts/folia-smoke.sh.
# Source this file from a wrapper that sets ROOT. Requires bash, jar, java and ps on PATH;
# curl is only needed when a server JAR is downloaded through a *_DOWNLOAD_URL variable.

smoke_root() {
    (cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
}

smoke_project_version() {
    sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$ROOT/pom.xml" | head -n 1
}

# Builds the one self-contained plugin JAR that the server loads.
#
# The library JAR in zero-distribution/ is a plain library: it has no plugin.yml and Paper refuses
# to load it from plugins/. The demo JAR is thin: it declares zero-paper as provided. The smoke
# bundle therefore merges the demo classes, its resources (plugin.yml, messages) and the shaded
# Zero tree into one JAR, exactly like the manual flow in examples/zero-demo/README.md.
smoke_build_bundle() {
    local output="$1"
    local version distribution demo demo_classes
    version="$(smoke_project_version)"
    distribution="$ROOT/zero-distribution/zero-paper/target/zero-paper-${version}.jar"
    demo="$ROOT/examples/zero-demo/target/zero-demo-${version}.jar"
    demo_classes="$ROOT/examples/zero-demo/target/classes"

    if [ "${SMOKE_REBUILD:-0}" = "1" ] || [ ! -f "$distribution" ] || [ ! -f "$demo" ] || [ ! -d "$demo_classes" ]; then
        echo "[smoke] building the library and the demo plugin (set SMOKE_REBUILD=1 to force)" >&2
        # clean avoids a stale shaded zero-paper artifact when only some modules were rebuilt.
        "$ROOT/mvnw" -B -ntp clean install -Dmaven.test.skip=true -Djacoco.skip=true -Dspotless.check.skip=true -Dmaven.javadoc.skip=true >&2
        "$ROOT/mvnw" -B -ntp -DskipTests -f "$ROOT/examples/zero-demo/pom.xml" package >&2
    fi
    [ -f "$distribution" ] || { echo "[smoke] missing library artifact: $distribution" >&2; return 1; }
    [ -f "$demo" ] || { echo "[smoke] missing demo artifact: $demo" >&2; return 1; }
    [ -d "$demo_classes" ] || { echo "[smoke] missing demo classes: $demo_classes" >&2; return 1; }

    local work
    work="$(mktemp -d "${TMPDIR:-/tmp}/zero-smoke-bundle.XXXXXX")" || return 1
    mkdir -p "$work/zero" "$(dirname "$output")"
    if ! jar --extract --file "$distribution" --dir "$work/zero" dev/akinova/zero; then
        rm -rf "$work"
        return 1
    fi
    rm -f "$output"
    if ! jar --create --file "$output" \
        -C "$demo_classes" . \
        -C "$work/zero" dev/akinova/zero \
        -C "$ROOT" LICENSE; then
        rm -rf "$work"
        return 1
    fi
    rm -rf "$work"
    smoke_verify_bundle "$output"
}

# Validates the assembled bundle without starting a server. This is the no-secret CI mode.
smoke_verify_bundle() {
    local bundle="$1"
    [ -f "$bundle" ] || { echo "[smoke] bundle not found: $bundle" >&2; return 1; }
    local entries
    entries="$(jar --list --file "$bundle")" || return 1
    local expected
    for expected in \
        "plugin.yml" \
        "com/example/zerodemo/ZeroDemoPlugin.class" \
        "com/example/zerodemo/SmokeCommand.class" \
        "messages/en.yml" \
        "messages/zh.yml" \
        "dev/akinova/zero/Zero.class" \
        "dev/akinova/zero/platform/paper/ZeroPlugin.class" \
        "dev/akinova/zero/platform/folia/FoliaPlatform.class"; do
        if ! printf '%s\n' "$entries" | grep -Fxq "$expected"; then
            echo "[smoke] self-contained demo bundle is missing $expected" >&2
            return 1
        fi
    done
    local work plugin
    work="$(mktemp -d "${TMPDIR:-/tmp}/zero-smoke-verify.XXXXXX")" || return 1
    jar --extract --file "$bundle" --dir "$work" plugin.yml || { rm -rf "$work"; return 1; }
    plugin="$(cat "$work/plugin.yml")"
    rm -rf "$work"
    if ! printf '%s\n' "$plugin" | grep -q "^version: $(smoke_project_version)$"; then
        echo "[smoke] bundle plugin.yml does not carry project version $(smoke_project_version)" >&2
        return 1
    fi
    if ! printf '%s\n' "$plugin" | grep -q "^folia-supported: true$"; then
        echo "[smoke] bundle plugin.yml must declare folia-supported: true for the Folia smoke path" >&2
        return 1
    fi
    if printf '%s\n' "$plugin" | grep -q "^libraries:"; then
        echo "[smoke] bundle plugin.yml must not rely on Paper's library resolver" >&2
        return 1
    fi
    local size
    size="$(wc -c < "$bundle" | tr -d ' ')"
    echo "[smoke] verified self-contained bundle $bundle (${size} bytes)"
}

# Compile against the local build, then verify both artifacts use the same relocation prefix.
smoke_build_particles() {
    local bundle="$ROOT/examples/zero-particle/target/particle-demo-1.0.0.jar"
    "$ROOT/mvnw" -B -ntp -f "$ROOT/examples/zero-particle/pom.xml" clean package >&2 || return 1
    local entries expected
    entries="$(jar --list --file "$bundle")" || return 1
    for expected in \
        "plugin.yml" \
        "com/example/particles/ParticleDemo.class" \
        "com/example/libs/particledemo/zero/Zero.class" \
        "com/example/libs/particledemo/zero/particle/ZeroParticle.class"; do
        if ! grep -Fxq "$expected" <<< "$entries"; then
            echo "[smoke] relocated particle demo is missing $expected" >&2
            return 1
        fi
    done
    echo "[smoke] verified relocated particle demo $bundle" >&2
}

# No-secret self-check: build and validate both plugins without a server JAR.
smoke_bundle_only() {
    local output="${SMOKE_BUNDLE:-$ROOT/target/smoke/zero-demo-local.jar}"
    smoke_build_bundle "$output" || return 1
    smoke_build_particles
}

smoke_pid_alive() {
    local pid="$1"
    kill -0 "$pid" 2>/dev/null || return 1
    local state
    state="$(ps -p "$pid" -o stat= 2>/dev/null | tr -d '[:space:]')"
    case "$state" in
        Z*) return 1 ;;
    esac
    return 0
}

smoke_wait_for() {
    local log="$1" pattern="$2" timeout="$3" pid="$4" label="$5"
    local start now
    start="$(date +%s)"
    while true; do
        if grep -qF -- "$pattern" "$log" 2>/dev/null; then
            return 0
        fi
        if ! smoke_pid_alive "$pid"; then
            echo "[smoke] server exited before $label" >&2
            return 1
        fi
        now="$(date +%s)"
        if [ $((now - start)) -ge "$timeout" ]; then
            echo "[smoke] timed out after ${timeout}s waiting for $label ($pattern)" >&2
            return 1
        fi
        sleep 1
    done
}

smoke_show_log() {
    local log="$1"
    echo "[smoke] last 80 lines of $log:" >&2
    tail -n 80 "$log" >&2 || true
}

# Loads the bundle on a real server, waits for readiness, runs zero-smoke, waits for the marker and
# stops the server. Exits non-zero on any timeout, unexpected plugin error or missing marker.
smoke_run_server() {
    local kind="$1" server_jar="$2" work="$3" log="$4"
    local server_dir="$work/server"
    local bundle="$work/zero-demo-local.jar"
    local ready_timeout="${SMOKE_READY_TIMEOUT:-240}"
    local command_timeout="${SMOKE_COMMAND_TIMEOUT:-60}"
    local stop_timeout="${SMOKE_STOP_TIMEOUT:-90}"

    # Build before touching the work directory: a clean rebuild removes target/ and recreates
    # everything under the bundle output path.
    smoke_build_bundle "$bundle" || return 1

    local particles="$ROOT/examples/zero-particle/target/particle-demo-1.0.0.jar"
    smoke_build_particles || return 1

    # Keep the Paperclip cache, extracted server and libraries between runs so a retry does not
    # download the server again; reset only plugins, worlds and generated configuration.
    mkdir -p "$server_dir"
    rm -rf "$server_dir/plugins" "$server_dir/world" "$server_dir/world_nether" \
        "$server_dir/world_the_end" "$server_dir/logs" "$server_dir/config"
    mkdir -p "$server_dir/plugins/ZeroDemo/messages"
    cp "$bundle" "$server_dir/plugins/zero-demo-local.jar"
    cp "$particles" "$server_dir/plugins/zero-particle-local.jar"
    cp "$ROOT"/examples/zero-demo/src/main/resources/messages/*.yml "$server_dir/plugins/ZeroDemo/messages/"
    printf 'eula=true\n' > "$server_dir/eula.txt"
    local port="${SMOKE_PORT:-}"
    if [ -z "$port" ]; then
        case "$kind" in
            Folia) port=25578 ;;
            *) port=25577 ;;
        esac
    fi
    cat > "$server_dir/server.properties" <<PROPS
server-ip=127.0.0.1
online-mode=false
server-port=$port
level-type=minecraft:normal
spawn-protection=0
max-players=1
view-distance=4
PROPS

    local fifo="$work/stdin.fifo" pid="" watchdog="" exit_code=0 status=0
    rm -f "$fifo"
    mkfifo "$fifo" || return 1
    exec 3<>"$fifo"
    ( cd "$server_dir" && exec java -Dzero.smoke.particles=true -Xms512M -Xmx1G -jar "$server_jar" --nogui <&3 >"$log" 2>&1 ) &
    pid=$!

    if smoke_wait_for "$log" "Done (" "$ready_timeout" "$pid" "server readiness (Done ()"; then
        echo "[smoke] $kind server is ready; sending zero-smoke" >&2
        printf 'zero-smoke\n' >&3
        printf 'particle-smoke\n' >&3
        if smoke_wait_for "$log" "ZERO-SMOKE OK" "$command_timeout" "$pid" "ZERO-SMOKE OK" &&
           smoke_wait_for "$log" "ZERO-PARTICLE OK" "$command_timeout" "$pid" "ZERO-PARTICLE OK"; then
            echo "[smoke] ZERO-SMOKE OK and ZERO-PARTICLE OK observed; stopping the server" >&2
            printf 'stop\n' >&3
            ( sleep "$stop_timeout"; smoke_pid_alive "$pid" && kill -9 "$pid" 2>/dev/null || true ) &
            watchdog=$!
            wait "$pid"
            exit_code=$?
            kill "$watchdog" 2>/dev/null || true
            wait "$watchdog" 2>/dev/null || true
            if [ "$exit_code" -ne 0 ]; then
                echo "[smoke] server exited with status $exit_code after stop (stopped by force?)" >&2
                status=1
            fi
        else
            status=1
        fi
    else
        status=1
    fi

    if [ "$status" -ne 0 ]; then
        if smoke_pid_alive "$pid"; then
            kill "$pid" 2>/dev/null || true
            sleep 1
            kill -9 "$pid" 2>/dev/null || true
        fi
        wait "$pid" 2>/dev/null || true
        exec 3>&-
        smoke_show_log "$log"
        return 1
    fi

    exec 3>&-
    if ! grep -qF "ZERO-SMOKE OK" "$log"; then
        echo "[smoke] log does not contain ZERO-SMOKE OK" >&2
        smoke_show_log "$log"
        return 1
    fi
    if grep -qE "Could not load plugin|NoClassDefFoundError|Error occurred while (enabling|disabling|loading)" "$log"; then
        echo "[smoke] server log reports a plugin load, enable or disable error" >&2
        smoke_show_log "$log"
        return 1
    fi
    if ! grep -qE "Stopping server|Stopping the server" "$log"; then
        echo "[smoke] server log has no clean-stop marker" >&2
        smoke_show_log "$log"
        return 1
    fi
    echo "[smoke] $kind smoke passed: bundle loaded, ZERO-SMOKE OK observed, clean stop"
}
