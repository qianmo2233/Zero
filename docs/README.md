# Documentation map

[English](../README.md) · [简体中文](../README.zh-CN.md) · [Zero-Docs](https://github.com/qianmo2233/Zero-Docs) · [中文导读](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/getting-started/index.mdx)

Maintain guides and the documentation site in [Zero-Docs](https://github.com/qianmo2233/Zero-Docs).
Keep engineering policies, ADRs and release notes here in Zero. The site follows Zero-Docs `main` and keeps the latest documentation unversioned, with older releases under
`/docs/<version>/`. A release note describes a version's changes, and the Maven repository determines
whether a server can resolve it. The site groups pages by product module: **Zero Core** for the
library and its optional Zero Ultraft recipe extension, and **Zero Database** for the optional database artifact.

## Plugin authors

| Goal | Start here | Continue with |
| --- | --- | --- |
| Ship a first command | [Requirements](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/getting-started/requirements.mdx) · [Quick start](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.md) | [First-run checks](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/getting-started/troubleshooting.mdx) · [Next steps](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/getting-started/next-steps.mdx) |
| Keep a JavaPlugin lifecycle | [Incremental adoption](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/getting-started/progressive-adoption.mdx) | [Plain plugin](../examples/zero-plain/README.md) |
| Choose how to package Zero | [Distribution and loading](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/core-concepts/platform-and-access-modes.mdx) | [Shade](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.md#package-zero-with-maven-shade) · [Libraries sample](../examples/zero-demo-libraries/README.md) · [Paper loader](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.md#paper-plugin-loader) |
| Define a recipe | [Core and Zero Ultraft](recipes.md) | [Runnable example](../examples/zero-ultraft/README.md) |
| Build a feature | [Task guides](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/guides/index.mdx) · [Cookbook](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/cookbook.md) | [Demo plugin](../examples/zero-demo/README.md) |
| Save and query data | [Data guide](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/guides/data.mdx) · [Fluent queries](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/database.md#fluent-queries) | [Data API](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/api-reference/data.mdx) |
| Use a database or explicit migrations | [Zero Database](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/database.md) | [Public type index](../compatibility/api-index.json) |
| Look up a type or method | [API reference](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/api-reference/index.mdx) | [Public type index](../compatibility/api-index.json) |
| Understand startup and shutdown | [Core concepts](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/core-concepts/index.mdx) | [Lifecycle](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/core-concepts/lifecycle.mdx) · [Injection](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/core-concepts/dependency-injection.mdx) |
| Choose an execution context | [Runtime and threading](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/core-concepts/runtime-and-threading.mdx) | [Folia and regions](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/folia-and-regions.mdx) · [Execution reference](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/api-reference/execution.mdx) |
| Integrate a custom platform | [Advanced topics](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/index.mdx) | [SPI adapters](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/spi-and-adapters.mdx) · [Custom platforms](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/custom-platform.mdx) |
| Port an existing plugin | [UltiTools migration](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/migration/ultitools.md) | [Zero upgrade ledger](deprecation.md) |

## Operators and maintainers

- **Before deployment**, check [server and class loading support](../COMPATIBILITY.md),
  [Folia ownership](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/folia-and-regions.mdx) and
  [data capacity](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/performance-and-capacity.mdx).
- **When a plugin fails**, match the symptom to the [diagnosis guide](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/guides/errors.mdx)
  and the [error catalog](error-codes/README.md).
- **Before upgrading**, read the [release index](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/development/releases/index.mdx),
  the [upgrade ledger](deprecation.md) and the [changelog](../CHANGELOG.md). Back up the plugin data
  folder before changing schemas.

## Contributors

Start with [Contributing](../CONTRIBUTING.md) and
[Build and checks](../PROJECT.md). Use the [contributor index](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/development/index.mdx)
for the review and release workflow.

| If a change affects… | Update or consult | Reviewer |
| --- | --- | --- |
| Supported behavior, servers or class loading | [Compatibility](../COMPATIBILITY.md), quick start, samples and both READMEs | Release owner |
| A public API | [Type index](../compatibility/api-index.json), Javadoc, guide, reference, migration and deprecation notes | API owner |
| Diagnostics | [Error codes](error-codes/README.md) and trigger tests | Diagnostics owner |
| Module boundaries or a structural rule | [Current tree](architecture/current-tree.md), [rules](architecture/rules.md), [decisions](adr/README.md), [debt](architecture/debt.md) | Architecture owner and [slice owners](architecture/owners.md) |
| UltiTools parity | [Comparison](architecture/ultitools-gap-audit.md) and [migration guide](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/migration/ultitools.md) | Architecture and release owners |
| Startup or a hot path | [Benchmark method](benchmarks.md) and [JMH harness](../zero-benchmarks/README.md) | Performance owner |
| A release | [Release checklist](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/development/releases/index.mdx), [notes](releases/) and [changelog](../CHANGELOG.md) | Release owner |
| Documentation or site routing | [Site workflow](https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/development/docs-site.mdx), [shared source map](https://github.com/qianmo2233/Zero-Docs/blob/main/website/docs.config.mjs) and [local setup](https://github.com/qianmo2233/Zero-Docs/blob/main/website/README.md) | Documentation owner |

## Project records kept in the repository

The documentation site publishes the developer-facing guides, API reference and the project records
contributors need most. Internal governance records stay in the repository:

- [Slice owners](architecture/owners.md) — who owns each slice and how review routing works.
- [Technical debt](architecture/debt.md) — accepted exceptions with owner, expiry version and exit condition.
- [UltiTools gap audit](architecture/ultitools-gap-audit.md) — the comparison against UltiTools, closed gaps and deferred capabilities.
- [Original design](zero-design.md) — the Chinese proposal written against UltiTools on 2026-12-08. Preserve that history; accepted decisions and the current tree describe the implementation. Use [ADR-0007](adr/0007-data-slice-and-async-json.md) and the [migration guide](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/migration/ultitools.md) in place of the original data example and appendix B.

## Source files and generated output

Edit the repository Markdown or MDX linked above. Keep a fact in its owner document and link to it
elsewhere. Record the command or snapshot date for measurements. In the separate Zero-Docs checkout, site articles live under
`website/content/docs/<locale>/(latest)/<module>/`; module and version root navigation is generated
from `Zero-Docs/website/docs.config.mjs`. Section navigation stays in the nearest `meta.json`. Released
documentation versions are frozen under `<version>/<module>/` by `pnpm docs:archive`.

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
