# Documentation map

[English](../README.md) · [简体中文](../README.zh-CN.md) · [Zero-Docs](https://github.com/qianmo2233/Zero-Docs) · [中文导读](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/getting-started/)

Maintain guides and the documentation site in [Zero-Docs](https://github.com/qianmo2233/Zero-Docs).
Keep engineering policies, ADRs and release notes here in Zero. The site follows Zero-Docs `main` and keeps the latest documentation unversioned, with older releases under
`/docs/<version>/`. A release note describes a version's changes, and the Maven repository determines
whether a server can resolve it. The site groups guides by task and reserves module names for API reference.
Contributor workflows, decisions and release operations stay in the repositories.

## Plugin authors

| Goal | Start here | Continue with |
| --- | --- | --- |
| Ship a first command | [Requirements](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/requirements/) · [Quick start](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/installation/) | [First-run checks](https://qianmo2233.github.io/Zero-Docs/docs/troubleshooting/first-run/) · [Next steps](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/next-steps/) |
| Keep a JavaPlugin lifecycle | [Incremental adoption](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/progressive-adoption/) | [Plain plugin](../examples/zero-plain/README.md) |
| Choose how to package Zero | [Distribution and loading](https://qianmo2233.github.io/Zero-Docs/docs/concepts/platform-and-access-modes/) | [Shade](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/installation/#package-zero-with-maven-shade) · [Libraries sample](../examples/zero-demo-libraries/README.md) · [Paper loader](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/installation/#paper-plugin-loader) |
| Draw or animate particles | [Particle effects](https://qianmo2233.github.io/Zero-Docs/docs/guides/particles/) | [Runnable example](../examples/zero-particle/README.md) |
| Define a recipe | [Core and Zero Ultraft](https://qianmo2233.github.io/Zero-Docs/docs/guides/recipes/) | [Runnable example](../examples/zero-ultraft/README.md) |
| Build a feature | [Task guides](https://qianmo2233.github.io/Zero-Docs/docs/guides/) · [Example projects](https://qianmo2233.github.io/Zero-Docs/docs/examples/) | [Demo plugin](../examples/zero-demo/README.md) |
| Save and query data | [Data guide](https://qianmo2233.github.io/Zero-Docs/docs/guides/data/) · [Fluent queries](https://qianmo2233.github.io/Zero-Docs/docs/guides/data/queries/) | [Data API](https://qianmo2233.github.io/Zero-Docs/docs/api/zero-core/data/) |
| Use a database or explicit migrations | [Zero Database](https://qianmo2233.github.io/Zero-Docs/docs/guides/data/backends/) | [Public type index](../compatibility/api-index.json) |
| Look up a type or method | [API reference](https://qianmo2233.github.io/Zero-Docs/docs/api/) | [Public type index](../compatibility/api-index.json) |
| Understand startup and shutdown | [Core concepts](https://qianmo2233.github.io/Zero-Docs/docs/concepts/) | [Lifecycle](https://qianmo2233.github.io/Zero-Docs/docs/concepts/lifecycle/) · [Injection](https://qianmo2233.github.io/Zero-Docs/docs/concepts/dependency-injection/) |
| Choose an execution context | [Runtime and threading](https://qianmo2233.github.io/Zero-Docs/docs/concepts/runtime-and-threading/) | [Folia and regions](https://qianmo2233.github.io/Zero-Docs/docs/guides/folia/) · [Execution reference](https://qianmo2233.github.io/Zero-Docs/docs/api/zero-core/execution/) |
| Integrate a custom platform | [Technical reference](https://qianmo2233.github.io/Zero-Docs/docs/api/) | [SPI adapters](https://qianmo2233.github.io/Zero-Docs/docs/guides/adapters/) · [Custom platforms](https://qianmo2233.github.io/Zero-Docs/docs/guides/platforms/) |
| Port an existing plugin | [UltiTools migration](https://qianmo2233.github.io/Zero-Docs/docs/migration/ultitools/) | [Zero upgrade ledger](deprecation.md) |

## Operators and maintainers

- **Before deployment**, check [server and class loading support](../COMPATIBILITY.md),
  [Folia ownership](https://qianmo2233.github.io/Zero-Docs/docs/guides/folia/) and
  [data capacity](https://qianmo2233.github.io/Zero-Docs/docs/api/capacity/).
- **When a plugin fails**, match the symptom to the [diagnosis guide](https://qianmo2233.github.io/Zero-Docs/docs/troubleshooting/errors/)
  and the [error catalog](error-codes/README.md).
- **Before upgrading**, read the [release index](https://qianmo2233.github.io/Zero-Docs/docs/migration/changes/),
  the [upgrade ledger](deprecation.md) and the [changelog](../CHANGELOG.md). Back up the plugin data
  folder before changing schemas.

## Contributors

Start with [Contributing](../CONTRIBUTING.md) and
[Build and checks](../PROJECT.md). Use the [release checklist](release-checklist.md)
for the review and release workflow.

| If a change affects… | Update or consult | Reviewer |
| --- | --- | --- |
| Supported behavior, servers or class loading | [Compatibility](../COMPATIBILITY.md), quick start, samples and both READMEs | Release owner |
| A public API | [Type index](../compatibility/api-index.json), Javadoc, guide, reference, migration and deprecation notes | API owner |
| Diagnostics | [Error codes](error-codes/README.md) and trigger tests | Diagnostics owner |
| Module boundaries or a structural rule | [Current tree](architecture/current-tree.md), [rules](architecture/rules.md), [decisions](adr/README.md), [debt](architecture/debt.md) | Architecture owner and [slice owners](architecture/owners.md) |
| UltiTools parity | [Comparison](architecture/ultitools-gap-audit.md) and [migration guide](https://qianmo2233.github.io/Zero-Docs/docs/migration/ultitools/) | Architecture and release owners |
| Startup or a hot path | [Benchmark method](benchmarks.md) and [JMH harness](../zero-benchmarks/README.md) | Performance owner |
| A release | [Release checklist](release-checklist.md), [notes](releases/) and [changelog](../CHANGELOG.md) | Release owner |
| Documentation or site routing | [Site workflow](https://github.com/qianmo2233/Zero-Docs/blob/main/website/README.md), [shared source map](https://github.com/qianmo2233/Zero-Docs/blob/main/website/docs.config.mjs) and [local setup](https://github.com/qianmo2233/Zero-Docs/blob/main/website/README.md) | Documentation owner |

## Project records kept in the repository

The documentation site publishes bilingual plugin guides and reference material. Contributors can consult these records here:

- [Slice owners](architecture/owners.md) — who owns each slice and how review routing works.
- [Technical debt](architecture/debt.md) — accepted exceptions with owner, expiry version and exit condition.
- [UltiTools gap audit](architecture/ultitools-gap-audit.md) — the comparison against UltiTools, closed gaps and deferred capabilities.
- [Original design](zero-design.md) — the Chinese proposal written against UltiTools on 2026-12-08. Preserve that history; accepted decisions and the current tree describe the implementation. Use [ADR-0007](adr/0007-data-slice-and-async-json.md) and the [migration guide](https://qianmo2233.github.io/Zero-Docs/docs/migration/ultitools/) in place of the original data example and appendix B.

## Source files and generated output

Edit the repository Markdown or MDX linked above. Keep a fact in its owner document and link to it
elsewhere. Record the command or snapshot date for measurements. In Zero-Docs, edit `website/content/docs/<locale>/(latest)/<section>/`.
Follow the [writing guide](https://github.com/qianmo2233/Zero-Docs/blob/main/authoring/README.md).
The [release checklist](release-checklist.md) covers source changes and versioned documentation.

| Output | Produced by | Commit |
| --- | --- | --- |
| `compatibility/api-index.json` | [API index refresh](../CONTRIBUTING.md#public-api-changes) | Yes, after review |
| `zero-distribution/zero-paper/target/` and `.flattened-pom.xml` | Maven packaging and verification | No |
| `zero-qa/target/site/jacoco-aggregate/jacoco.xml`, `target/sbom/zero-sbom.cdx.json` | Merged coverage and the supply-chain job | No |
| `target/hello-zero.zip` | [Quick-start exporter](../scripts/quickstart.py) | No |
| `Zero-Docs/reference/` | `pnpm import:zero /path/to/Zero` in `Zero-Docs/website/` | Yes, after review |
| `Zero-Docs/website/content/docs/` | Authored Markdown, MDX, section navigation and frozen version snapshots for both languages | Yes |
| `Zero-Docs/website/content/generated/` and `Zero-Docs/website/content/generated-assets/` | `pnpm sync` in `Zero-Docs/website/` | No |
| `Zero-Docs/website/out/` | `pnpm build` in `Zero-Docs/website/` | No |
