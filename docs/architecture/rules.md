# Rule inventory and checker status

Status: living document. Baseline: `0.10.0` (resource scopes and audit remediation). Owner: architecture owner. Review: every
rule change and every release.

The table distinguishes checks that run automatically from expectations that still need review.
The budget is 27 rules under [ADR-0012](../adr/0012-rule-inventory-and-package-map.md) and
[ADR-0014](../adr/0014-platform-spi-and-explicit-injection.md). Add the decision, owner and checker
together. Every automated failure blocks the build. Exceptions require an accepted decision and an
[expiring debt entry](debt.md).

## 1. Rule status

**Implemented** means a check enforces the stated scope. **Partial** identifies what still depends
on review, an optional environment or a missing test. **Deferred** means there is no checker yet.

| ID | Rule | Mechanism | Gate | Status | Owner |
| --- | --- | --- | --- | --- | --- |
| `ARCH-Z01` | `kernel` imports no `org.bukkit` / `io.papermc` / `com.mojang` / `net.minecraft`, calls no `Bukkit.*` | module classpath + ArchUnit | `ArchitectureTest#kernelIsPlatformFree` | implemented | architecture owner |
| `ARCH-Z02` | Both `bootstrap` and platform implementations depend on contracts in `api` and `kernel`. `data`/`bukkit`/`paper`/`folia` are the platform layer | module graph + ArchUnit `LayeredArchitecture` | `DependencyPolicyTest`, `ArchitectureTest#layersRespectDependencyDirection` | implemented; `bootstrap` never depends on an implementation module (`ARCH-Z22`). ArchUnit asserts a minimum production class count and that every production class maps to a layer and slice, so a misconfigured classpath cannot make the rule vacuous; `SourceRules` rejects public types in unassigned packages | architecture owner |
| `ARCH-Z03` | Cross-slice imports go through contract packages; no `.internal` leakage | ArchUnit | `ArchitectureTest#internalPackagesDoNotLeakAcrossSlices` | implemented; the composition root and the three platform entry packages are exempt (ADR-0006, ADR-0014) | architecture owner |
| `ARCH-Z04` | Slices are free of cycles | ArchUnit `SlicesRuleDefinition` | `ArchitectureTest#slicesAreFreeOfCycles` | implemented | architecture owner |
| `ARCH-Z05` | `Bukkit.*` only in `platform` (incl. `bukkit`/`paper`/`folia`) and `bootstrap` | ArchUnit | `ArchitectureTest#bukkitEntryPointIsOnlyUsedInPlatformOrBootstrap` | implemented | platform owner |
| `ARCH-Z06` | No static mutable registries; `ThreadLocal` cleaned or absent | javac AST source scan + two-instance tests | `SourceRulesTest`, `BukkitUiBackendTest` | partial: the AST scan catches static non-final fields, static final mutable collections/arrays, implicit interface fields, multi-line declarations and `InheritableThreadLocal`; UI double-instance dispatch is covered, the full classloader/unload test remains open | runtime owner |
| `ARCH-Z07` | Every public type has an API-index entry, status, `@since`, javadoc; public platform types only in the entry packages or explicitly indexed extension packages | generated API index + Javadoc scan | `ApiIndexTest` | implemented; the committed `compatibility/api-index.json` must match the sources and parse as schema 2. Since ADR-0025 the index covers public nested types (enclosing, dotted simple name) too; ADR-0027 adds `data.database` and raises the top-level budget to 112 while the nested budget stays 40. Rejects public types in unassigned packages and requires Javadoc/`@since` for nested types as well | API owner |
| `ARCH-Z08` | `.internal` types never appear in stable/provisional signatures | bytecode/signature scan | none yet | deferred; `PlatformTypeAllowlistTest` covers external platform types, not internal leakage | API owner |
| `ARCH-Z09` | Platform types stay inside the controlled list; no CraftBukkit/NMS reflection | ArchUnit + signature scan + source scan | `ArchitectureTest`, `SourceRulesTest`, `PlatformTypeAllowlistTest` | implemented: `PlatformTypes` is the single allowlist source and is exported verbatim into the API index `platformTypes`; the signature scan covers public fields, method/constructor parameters and returns, generic arguments, arrays, varargs, superclasses, interfaces and type-parameter bounds. `PlatformTypeAllowlistSelfTest` proves detection with 12 leak fixtures, and the allowlist is closed (all 18 entries are actually used; mechanism types are not included). ADR-0017 adds `EntityType`/`Chunk`; ADR-0020 adds `Event`/`EventPriority`; ADR-0023 adds `Enchantment`/`CustomModelData` | platform owner |
| `ARCH-Z10` | No project package-name literals, relative resource paths or `ServiceLoader`; resources use absolute paths | 18-check javac AST source scan + relocation IT | `SourceRulesTest`, `RelocationIT` | implemented: the AST scan covers every bypass found by the audit (static-final mutable collections/arrays, implicit interface statics, multi-line declarations, `InheritableThreadLocal`, `ProcessBuilder`, `Thread.ofVirtual`/`ThreadPoolExecutor`/`CompletableFuture`/`Executors`/`ForkJoinPool`, `Bukkit::` method references, text-block package literals, variable `getResource`, `setAccessible`/`trySetAccessible`/`getDeclared*`/`MethodHandles`/`VarHandle`/`Class.forName`, static-import bypasses), restricts platform-class lookups to `platform.*` (`PLATFORM_CLASS_LOOKUP`), rejects unassigned packages (`UNASSIGNED_PACKAGE`) and scans `zero-benchmarks` too; 30+ fixtures plus clean fixtures self-test the engine. `RelocationIT` checks the shaded JAR by default (third-party classes, services, Maven metadata, package-name literals) and, under `-P relocation`, loads every relocated class and checks behavior; CI/release run `clean verify -P relocation` and assert the relocated JAR exists so the deep test cannot silently skip | architecture owner |
| `ARCH-Z11` | Every published POM has no dependencies; only Paper/Adventure and plugin-supplied database drivers appear as `provided`; self-contained core and optional database artifacts; no agent | Enforcer + POM/JAR tests | `pom.xml`, `DependencyPolicyTest`, `PublishArtifactIT` | implemented; `Poms` reads profiles and `dependencyManagement`, the root management allowlist is exact and versions come from properties, no module/profile may hide a dependency, and examples/benchmark versions are guarded. The published POM must also omit dependency management, profiles and the internal build while keeping license/developer metadata, and the shaded JAR must stay third-party-free; the database JAR must stay driver-free and absent from core | release owner |
| `ARCH-Z12` | Banned package names; every contract package has `package-info.java` | javac syntax-tree scan + policy test | `SourceRulesTest`, `RepositoryPolicyTest` | implemented | architecture owner |
| `ARCH-Z13` | File ≤ 600 lines; public method budget ≤ 20/30 | source scan | `SourceRulesTest` | partial: file length is checked; the method budget remains deferred | architecture owner |
| `ARCH-Z14` | Every registration has an owner whose close is driven by `Zero` | ledger + scope tests | `RegistrationLedgerTest`, `ZeroIntegrationTest`, `ZeroTemporaryListenerTest`, `ZeroScopeTest`, `ZeroScopeIntegrationTest` | implemented for commands, component and temporary listeners, tasks, UI shutdown and resources attached to a scope; `Zero.close()` closes outstanding scopes before the registration ledger and container `@PreDestroy`, while the temporary-listener registry adds one aggregate ledger entry (ADR-0024) | runtime owner |
| `ARCH-Z15` | `kernel` tests load no Paper; every slice has a server-free test; a composition-root and a Folia lane exist | module classpath + CI | `KernelLaneTest`, `CommandCompilerTest`, `AdventureTextBackendTest`, `TaskSchedulerTest`, `ItemsTest`, `ItemDataComponentsTest`, `DataStoreTest`, `YamlConfigBinderTest`, `BukkitUiBackendTest`, `FoliaRuntimeBackendTest`, `SelectionSemanticsTest`, `PlayersSelectionTest`, `SelectionThreadingTest`, `SignalCoreTest`, `SignalScopeTest`, `SignalCompositionTest`, `SignalAsyncTest`, `SignalShopScenarioTest`, `UiIntegrationTest`, `ZeroIntegrationTest`, `ZeroTemporaryListenerTest`, `ZeroScopeTest`, `ZeroScopeConcurrencyTest`, `ZeroScopeIntegrationTest`, `TemporaryListenersTest`, `BukkitListenerRegistrarTest`, `BukkitScopedCommandTest`, `ExecutionImplTest`, `BukkitExecutionServiceTest`, `ProgressiveAdoptionTest` | implemented: every slice has a module-local or MockBukkit lane; the kernel lane has no Paper; the bootstrap compile classpath excludes implementation modules | slice owners |
| `ARCH-Z16` | No runtime download, `System.exit`, global executor or external process | javac syntax-tree scan | `SourceRulesTest` | implemented; the scan covers virtual threads, `ThreadPoolExecutor`, `CompletableFuture`, `ProcessBuilder`, network access and `System.exit` | architecture owner |
| `ARCH-Z17` | Command declarations are validated before registration; duplicate roots are rejected | compiler + tests | `CommandCompilerTest`, `ZeroIntegrationTest` | implemented | command owner |
| `ARCH-Z18` | Configuration validates before mutation; missing keys are written with comments and unknown keys survive | binder + tests | `YamlConfigBinderTest`, `ZeroIntegrationTest` | implemented | config owner |
| `ARCH-Z19` | Item markers and JSON snapshots preserve every typed and controlled spec field. Raw server components are excluded | item tests | `ItemsTest`, `ItemDataComponentsTest`, `ItemJsonSnapshotTest`, `ItemSnapshotValidationTest`, `ItemIntegrationTest` | implemented; ADR-0023 adds typed component fields, component removal/reset, value equality and snapshot version/strict validation while raw `data(...)` stays runtime-only. `zero.items()` uses one plugin marker for both render overloads | item owner |
| `ARCH-Z20` | Validate entity declarations, quarantine corrupt files and replace individual files atomically where supported | data tests | `DataStoreTest`, `DataRegressionTest` | implemented; JSON parsing caps depth/size and rejects non-finite numbers, quarantine falls back to a non-atomic move, and query values are validated against the column type | data owner |
| `ARCH-Z21` | UI clicks and drags are cancelled, sessions are removed on quit, shutdown closes sessions and forms collect required fields | UI tests | `BukkitUiBackendTest`, `UiIntegrationTest` | implemented; dialog rendering is supplied by the platform presenter, a missing registry reports `ZERO-5008`, and `Confirm`/`Form` disable Escape dismissal | ui owner |
| `ARCH-Z22` | `bootstrap` compile classpath contains no implementation module; the composition root imports no `data`/`bukkit`/`paper`/`folia` class | Enforcer + ArchUnit + POM policy | `ArchitectureTest#bootstrapDependsOnlyOnAbstractions`, `DependencyPolicyTest#bootstrapHasNoImplementationDependencies` | implemented; fixture `BootstrapPlatformFixture` proves it fires | entry owner |
| `GOV-Z01` | Structural changes have an ADR with resolvable references | review process + workflow | `.github/workflows/adr-check.yml` | partial. The workflow reads the PR's changed files and, for structural paths (root/module POMs, `zero-qa` gates, `docs/adr/**`, `rules.md`, the API index, `zero-distribution/**`), requires an `ADR-NNNN` reference in the PR body and records it; reviewers still judge whether the decision is right | maintainer |
| `GOV-Z02` | API index, deprecation ledger, migration table and changelog stay consistent | consistency test + export check | `DocumentationConsistencyTest`, `website/scripts/check-export.mjs` | implemented for version/baseline, POM-derived toolchain versions, CHANGELOG's latest release, API counts/budgets against COMPATIBILITY and the English/Chinese references, quickstart and example versions, release-note presence and the ADR/migration index; the export check verifies the generated catalog (121 rows, nested types, summary total). The full deprecation ledger review stays manual | API owner |
| `GOV-Z03` | Error codes are unique, in a declared segment and catalogued | policy test | `RepositoryPolicyTest#errorCodeCatalogIsConsistent` | implemented; it checks the exact catalog header, six columns, active test-file existence, every `ErrorCode` constant being catalogued and referenced, no active catalog code without a constant, and no hardcoded `ZERO-*` literal in production outside `ErrorCode.java` | diagnostics owner |
| `GOV-Z04` | PR and release checklists and changelog stay in sync; release tags are signed | CI + release workflow | `.github/workflows/release.yml`, `docs/releases/` | implemented: a signed annotated `vX.Y.Z` tag is required and verified with `git verify-tag` plus `MAVEN_GPG_PRIVATE_KEY`; missing Central/GPG credentials fail the release instead of skipping; the workflow runs `clean verify -P relocation`, waits up to 10 minutes for the POM to appear on `repo1.maven.org` before creating the GitHub release, and removes the temporary GPG home and Maven settings. Tag↔POM version match is checked | release owner |
| `GOV-Z05` | Verify releases and the main branch, including Javadoc, coverage and real-server smoke | CI + release workflow | `pom.xml`, `.github/workflows/ci.yml`, `.github/workflows/release.yml` | partial. `zero-qa` runs JaCoCo `report-aggregate` over the six library modules and `CoverageGateTest` enforces aggregate ≥70% plus per-module floors (kernel 75/api 75/data 55/bukkit 65/bootstrap 30/paper-platform 50; the merged report attributes integration tests to bootstrap). Real-server smoke: the bundle self-check always runs, and a missing download URL produces an explicit warning and a SKIPPED job-summary entry instead of a silent pass; the real launch depends on configured secrets | release owner |

## 2. Gate locations

| Gate | Test class | Phase |
| --- | --- | --- |
| Layers, slices, cycles, internal leaks, kernel purity, data purity, Bukkit access, root package, bootstrap abstraction | `ArchitectureTest` | `test` |
| Rule non-vacuity | `ArchitectureRuleSelfTest` (one fixture set per rule), `SourceRulesSelfTest` | `test` |
| Forbidden APIs, package names, resource paths, static state, file length, unassigned packages, platform class lookups | `SourceRulesTest` | `test` |
| Contract packages, docs presence, ADR enumeration/template/dates, error catalog, debt expiry | `RepositoryPolicyTest` | `test` |
| POM scopes, managed dependencies, profiles and allowlists | `DependencyPolicyTest` | `test` |
| Public API index, layered budgets, Javadoc/`@since`, nested types | `ApiIndexTest` | `test` |
| Version/baseline/toolchain facts, API counts, quickstart and example versions, CHANGELOG head | `DocumentationConsistencyTest` | `test` |
| Startup scan budget (100 components + 20 commands; CI threshold 1500 ms, target 100 ms) | `StartupScanBudgetTest` | `test` in `zero-qa` |
| CI workflow policy (jobs, pinned actions, secrets, smoke/supply-chain lanes) | `CiWorkflowPolicyTest` | `test` in `zero-qa` |
| Kernel lane classpath | `KernelLaneTest` | `test` (`zero-kernel` module) |
| Composition-root classpath (no implementation module) | `DependencyPolicyTest`, `ARCH-Z22` ArchUnit rule | `test` (validate + qa gate) |
| Platform ports, catalog rendering, Paper/Folia backend wiring | `AdventureTextBackendTest`, `TaskSchedulerTest`, `PaperPlatformTest`, `FoliaRuntimeBackendTest`, `FoliaPlatformTest` | `test` (`zero-paper-platform` module) |
| End-to-end activation, listeners, tasks, close | `ZeroIntegrationTest` (MockBukkit) | `test` (`zero-paper-platform` module; it exercises `zero-bootstrap` but lives in the platform test tree) |
| Self-contained POM, third-party-free JAR, size budget, platform isolation | `PublishArtifactIT` (one per distribution) | `verify` (Failsafe) |
| Published JAR integrity and the relocated JAR class-load/API check | `RelocationIT` | `verify` (Failsafe; the deep relocated check needs `-P relocation`) |
| Structure report | `StructureReportIT` | `verify` (Failsafe) |
| Merged coverage: one aggregate threshold plus per-module floors | `CoverageGateTest` reading `zero-qa/target/site/jacoco-aggregate/jacoco.xml` | `test` in `zero-qa`; run the full reactor `verify` first, or pass `-Dzero.coverage.skip=true` |
| Self-contained demo bundle and (with a server download) real-server smoke | `scripts/smoke-bundle.sh --bundle-only` via `scripts/paper-smoke.sh` / `scripts/folia-smoke.sh` | CI smoke jobs (bundle always; server when the secret is configured) |
| Dependency SBOM and OSV vulnerability scan | `scripts/supply-chain.py` | CI `supply-chain` job (HIGH/CRITICAL block compile/runtime dependencies) |
| Documentation site export and generated type catalog | `website/scripts/check-export.mjs` via `pnpm build` | Docs workflow |

## 3. Zero baseline

This repository has no structural baseline file and never will. Any violation fails the build.
Exceptions exist only as an accepted ADR plus a row in [`debt.md`](debt.md) with an owner, a created
version, an expiry version and an exit condition. Expired rows fail `RepositoryPolicyTest`; an
exception never crosses a major version and never covers a whole package or slice.

## 4. Deferred work

1. `.internal` signature leakage (`ARCH-Z08`) still needs a bytecode/signature scan.
2. Public method budget enforcement (`ARCH-Z13` remainder).
3. Full classloader/unload double-instance test (`ARCH-Z06` remainder).
4. Real-server coverage for `plugin.yml` libraries and a `paper-plugin.yml` loader. The smoke
   scripts now assemble and validate one self-contained bundle (and `--bundle-only` runs without a
   server), and the relocation test loads a relocated JAR when `-P relocation` is active. The
   library-resolver modes remain bundle-checked but not server-tested; follow the
   [demo instructions](../../examples/zero-demo/README.md) and record actual server logs separately.
5. Japicmp report-only comparison for 0.x releases.
6. A real-client UI interaction test; the dialog presenter is fake-tested and the live path needs
   a manual check.
7. API status promotion review. `ARCH-Z07` records status. The
   [per-release review](current-tree.md#6-per-release-review) remains manual.
8. Real Folia player/region interaction coverage. The real-server runs validate enable/disable,
   scheduling, commands, data and item/scope probes; live player interaction still needs the manual
   checklist. Tag-signature verification is covered by the release workflow.

None of these may be marked implemented in a pull request description until its checker exists and
fails on a fixture.

## 5. Changing a rule

- **Add:** ADR + checker + green current tree in one PR. A new rule and a new exception may not enter
  together.
- **Remove:** ADR explaining why the rule is no longer needed; update this inventory and the PR
  checklist.
- **Relax:** treat as removing the old rule and adding a weaker one; ADR required. Do not edit a
  constant in a pull request.
- Rule numbers are never reused. A deleted number stays a hole so old discussions remain resolvable.

## 6. Current exception

The M0 `archRule.failOnEmptyShould=false` override and `DEBT-Z001` were removed in `0.2.0`; every
rule is proven non-vacuous by its self-test and the current tree passes without the override.
