# Benchmarks

Status: living record. Baseline: `0.10.0`. Owner: performance owner. Review: every release and
whenever a start-up or per-call hot path changes.

[StartupBenchmark.resolveAndClose](../zero-benchmarks/src/main/java/dev/akinova/zero/benchmarks/StartupBenchmark.java)
measures container construction, resolution of three components and close. It is a container
resolve/close measurement: it excludes plugin activation, JAR scanning, server start-up, catalog
reads and data access. This standalone JMH project compiles against the locally installed
`zero-paper` JAR. See the
[capacity guide](../website/content/docs/en/%28documentation%29/advanced/performance-and-capacity.md)
for checks on a live plugin.

The seed design's activation target — 100 components and 20 commands under 100 ms — is measured by
`StartupScanBudgetTest` in `zero-qa`: it compiles a synthetic plugin, then times directory
discovery, class loading, annotation matching and declaration validation through
`ComponentScanner`. The enforced CI threshold is **1500 ms** on shared runners; the documented
target remains **100 ms on a warm server**. A local warm run is a smoke signal (roughly 1 ms in the
development environment), not a substitute for real-server data.

## Reproduce the smoke run

From the repository root with JDK 25 on `PATH`, build the library and the standalone harness.

```bash
./mvnw -B -ntp install
./mvnw -B -ntp -f zero-benchmarks/pom.xml package
java -jar zero-benchmarks/target/zero-benchmarks-0.10.0.jar StartupBenchmark.resolveAndClose \
    -f 1 -wi 1 -i 1 -w 1s -r 1s
```

CI builds the harness and runs the same benchmark as a smoke check
(`-f 1 -wi 0 -i 1 -w 500ms -r 500ms`) with no timing threshold; a compile error or a JMH failure
fails the job.

## Historical smoke baseline

Measured on 2026-12-08 with JDK 25 (Temurin 25.0.3), Apple Silicon macOS, one fork, one warm-up
iteration and one measurement second (`-f 1 -wi 1 -i 1 -w 1s -r 1s`):

| Benchmark | Mode | Score |
| --- | --- | --- |
| `StartupBenchmark.resolveAndClose` | `avgt` | `1.187 us/op` |

The dated result predates this checkout. For performance claims, compare multiple forks and
iterations on the same machine and JVM. Record the tested revision, flags, environment and variance
alongside the numbers.

## Real-server validation in 0.10.0

The 0.10.0 audit additionally ran Paper `26.3.build.258` and Folia 26.3 build 31 smoke flows (see
the [release notes](releases/0.10.0.md) and `audit/server/` evidence): the self-contained demo
bundle loads, `ZERO-SMOKE OK` is observed and the server stops cleanly. Paper also runs the arena
consumer plugin (`AUDIT-E2E OK stages=9`, `flush=ok`), and Folia passes the probe enable/disable,
item (78/78), scope (20/20), data persistence and command open/close checks. These are correctness
probes, not latency measurements.
