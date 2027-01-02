# Benchmarks

The standalone [JMH project](pom.xml) compiles against the locally installed `zero-paper`
and `zero-particle` artifacts. It is not part of the Maven reactor and does not ship.

- [StartupBenchmark](src/main/java/dev/akinova/zero/benchmarks/StartupBenchmark.java) measures
  container construction, resolution of three components and close. It is a container
  resolve/close measurement: it does not measure plugin activation, JAR discovery, server
  start-up, catalog reads or data access.
- The seed design's 100-component + 20-command activation scan budget is measured by
  `StartupScanBudgetTest` in `zero-qa`: it compiles a synthetic plugin, then times directory
  discovery, class loading, annotation matching and declaration validation through
  `ComponentScanner`. The enforced CI threshold is 1500 ms, deliberately generous for shared
  runners; the reference target is 100 ms on a warm server. Real-server measurements are recorded
  in [docs/benchmarks.md](../docs/benchmarks.md).

Follow the [build commands, smoke parameters and baseline](../docs/benchmarks.md) from the
repository root. Record the JVM, machine, flags and tested revision when comparing results.

[ParticleBenchmark](src/main/java/dev/akinova/zero/benchmarks/ParticleBenchmark.java) uses the matching
locally installed Zero Particle artifact and Paper API in the standalone benchmark runner. Select
`ParticleBenchmark` to measure sphere sampling, vector integration and frame reconstruction.
