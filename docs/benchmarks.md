# Benchmarks

Status: living record. Baseline: `0.13.0`. Owner: performance owner. Review: every release and
whenever a start-up or per-call hot path changes.

[StartupBenchmark.resolveAndClose](../zero-benchmarks/src/main/java/dev/akinova/zero/benchmarks/StartupBenchmark.java)
measures container construction, resolution of three components and close. It is a container
resolve/close measurement: it excludes plugin activation, JAR scanning, server start-up, catalog
reads and data access. This standalone JMH project compiles against the locally installed
`zero-paper` JAR. See the
[capacity guide](https://qianmo2233.github.io/Zero-Docs/docs/api/capacity/)
for checks on a live plugin.

The seed design's activation target — 100 components and 20 commands under 100 ms — is measured by
`StartupScanBudgetTest` in `zero-qa`: it compiles a synthetic plugin, then times directory
discovery, class loading, annotation matching and declaration validation through
`ComponentScanner`. The enforced CI threshold is **1500 ms** on shared runners; the documented
target remains **100 ms on a warm server**. In the `0.10.0` real-server probe on Paper
`26.3.build.258`, a plugin scanned 121 classes (100 components, 20 commands and the plugin entry)
in **39 ms** ([audit evidence](../audit/evidence/04-startup-scan.txt)). That probe includes the
real server's class loading and is the reference data for a local smoke run; the unit test's
synthetic measurement is not a substitute for real-server numbers.

## Reproduce the smoke run

From the repository root with JDK 25 on `PATH`, install the library and build the standalone
harness (the same commands CI uses):

```bash
./mvnw -B -ntp -DskipTests -Djacoco.skip=true install
./mvnw -B -ntp -f zero-benchmarks/pom.xml package
java -jar zero-benchmarks/target/zero-benchmarks-0.13.0.jar StartupBenchmark.resolveAndClose \
    -f 1 -wi 1 -i 1 -w 1s -r 1s
```

CI builds the harness and runs the same benchmark as a smoke check
(`-f 1 -wi 0 -i 1 -w 500ms -r 500ms`) with no timing threshold; a compile error or a JMH failure
fails the job. The harness is not part of the Maven reactor and does not ship.

## Historical smoke baseline

Measured on 2026-12-08 with JDK 25 (Temurin 25.0.3), Apple Silicon macOS, one fork, one warm-up
iteration and one measurement second (`-f 1 -wi 1 -i 1 -w 1s -r 1s`):

| Benchmark | Mode | Score |
| --- | --- | --- |
| `StartupBenchmark.resolveAndClose` | `avgt` | `1.187 us/op` |

The result was recorded on 2026-12-08, before the `0.10.0` release; rerun it before using it as a
regression claim. For performance claims, compare multiple forks and iterations on the same machine
and JVM. Record the tested revision, flags, environment and variance alongside the numbers.

## Real-server validation in 0.10.0

The `0.10.0` audit additionally ran Paper `26.3.build.258` and Folia 26.3 build 31 smoke flows (see
the [release notes](releases/0.10.0.md) and `audit/server/` evidence): the self-contained demo
bundle loads, `ZERO-SMOKE OK` is observed and the server stops cleanly. Paper also runs the arena
consumer plugin (`AUDIT-E2E OK stages=9`, `flush=ok`), and Folia passes the probe enable/disable,
item (78/78), scope (20/20), data persistence and command open/close checks. These are correctness
probes, not latency measurements. Real player and client interaction (dialogs, drag-and-drop and
Folia region interaction) remains a manual check; see the release notes' known limitations.

## Particle CPU probe

Build the standalone suite after installing the matching Core and Zero Particle jars.

```sh
./mvnw -B -ntp -f zero-benchmarks/pom.xml clean package
java -jar zero-benchmarks/target/zero-benchmarks-0.13.0.jar ParticleBenchmark -f 2 -wi 2 -i 3 -w 500ms -r 500ms -prof gc
```

This measures 256 Fibonacci samples, 256 vector integration steps and an isolated preview at
frame 120. The preview reconstructs the active emission window and draws the current layers
into a JMH consumer. Network delivery, visibility selection, tick scheduling and world collision
costs need separate server measurements.

Local source build on 2027-01-02, based on `9c9e9c1` with ADR-0032 applied. Apple M4 Max,
macOS arm64, Temurin 25.0.3, JMH 1.37, two forks and six measurements per case using the
command above. Errors are the confidence intervals reported by JMH.

| Operation | Average time (µs/op) | Allocated bytes/op |
| --- | ---: | ---: |
| Sample 256 sphere points | 1.965 ± 0.053 | < 1 |
| Integrate a vector for 256 steps | 1.389 ± 0.111 | 20,520 |
| Reconstruct and sample frame 120 | 32.981 ± 1.552 | 223,448 |

Previewing an arbitrary frame allocates a temporary simulation. For continuous animation, retain
a playback and let it advance. On the same machine Paper 26.3 build 258 and Folia 26.3 build 31
completed the console smoke flow with no connected players. Both verified a distant target hit
on the entity executor, a cancelled animation and an unresolved sweep in an unloaded chunk.
Those runs establish behavior only. Check player-visible density and packet load separately.
