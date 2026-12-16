---
title: "Releases"
description: "Review each version, check upgrade requirements and prepare a release."
---

Use these notes to plan an upgrade. Check [GitHub Releases](https://github.com/qianmo2233/Zero/releases)
for tags and downloadable assets. A note in this checkout can precede publication. Paper's
library resolver also needs the exact artifact version to be available in its configured repository.

## Version history

| Notes | Main change | What to check when upgrading |
| --- | --- | --- |
| [0.10.0](./0.10.0.md) | Typed item data components, resource scopes, runtime commands and the audit-remediation behaviour fixes | Rebuild against `0.10.0`; review custom `CommandInstaller` implementations, strict snapshot/validation behaviour, `ConfigModel.save()` output and the Folia shutdown fix. |
| [0.9.0](./0.9.0.md) | Zero branding, one Paper-family artifact, temporary listeners and execution contexts | Update imports to `dev.akinova.zero` and the coordinate to `dev.akinova:zero-paper`. Review custom platform overrides and the `ZeroPlugin` entry. |
| [0.8.0](./0.8.0.md) | Explicit declarations and lazy services | A plain builder can enable with zero declarations. Check the startup counts and initialize UI, data and newly bound configs on the global thread. |
| [0.7.0](./0.7.0.md) | Signals, effects, async loading and initial config hooks | Review cleanup of `AutoCloseable` entries in player caches and ownership of child scopes. |
| [0.6.0](./0.6.0.md) | Platform entry interfaces, default scan and selection | Recompile plugins built against 0.5.0. Replace platform constructors with interfaces or factories and implement `selection()` on custom platforms. |
| [0.5.0](./0.5.0.md) | Three distributions and explicit platform injection | Update `game` imports to `api`, choose one distribution and update the platform entry. |
| [0.4.0](./0.4.0.md) | Command policies, config save, query windows, pagination and reload | Register providers for keyed cooldowns and schedules. |
| [0.3.0](./0.3.0.md) | Inferred senders, deferred text and menu close callbacks | Use `@Arg` when a player parameter represents a target. |
| [0.2.0](./0.2.0.md) | Kernel data contracts, asynchronous JSON and Paper dialogs | Move imports to `kernel.data` and supply the ID type on entities and repositories. |
| [0.1.0](./0.1.0.md) | First public milestone | The original four-module layout is historical. |

Read every intervening version in the [migration ledger](../deprecation.md) and
[changelog](../changelog.md). Test on a copy of the data directory. Check a cold start,
the plugin's reload path if it has one, a clean shutdown and a restart using the same files.

## Maintainer checklist

1. Match the root POM, child POMs, standalone examples, descriptors and benchmark dependency.
   Check the versions in both READMEs, the quick start, site guides and compatibility policy.
2. Review the [public index](https://github.com/qianmo2233/Zero/blob/main/compatibility/api-index.json), [error catalog](../error-codes.md),
   [rule inventory](../architecture-rules.md), [debt expiries](../technical-debt.md)
   and [current tree](../repository-tree.md). Record any breaking behavior in the ledger.
3. File `docs/releases/<version>.md` and add its row above. Verify the quick-start example,
   all three standalone samples and the site using the [contributor commands](../contributing.md).
4. Run `./mvnw -B -ntp clean verify` and `./mvnw -B -ntp -P relocation verify`. Review the
   `zero-paper` JAR, its flattened POM, coverage and structure report.
   Record real-server checks separately, including skips and the server builds used.
5. The [release workflow](https://github.com/qianmo2233/Zero/blob/main/.github/workflows/release.yml) takes a signed
   annotated `v<version>` tag (or an explicit version on manual dispatch). It verifies the tag with
   `git verify-tag` and the GPG key, compares the version to the POM, runs
   `clean verify -P relocation`, and uses the matching Markdown notes. A rerun can replace assets
   on an existing release.
6. Missing Maven Central or signing credentials fail the release instead of skipping the deploy.
   After deployment the workflow waits for the POM to appear on `repo1.maven.org` (up to ten
   minutes) before creating the GitHub release, then uploads the JARs, sources and `SHA256SUMS`.
   Temporary GPG and Maven settings are cleaned up. Check the release notes, JARs, POMs and
   `SHA256SUMS`, and confirm Central visibility separately. The CI supply-chain job publishes an
   SBOM and OSV report; Dependabot covers the Maven, examples, benchmarks and website manifests.
