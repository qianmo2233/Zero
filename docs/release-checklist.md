# Maintainer release checklist

Use the [review matrix](README.md#contributors) before coordinating the two repositories. The release workflow describes future publication. Consult each release note for where its artifacts actually shipped.


1. **Archive the previous documentation in Zero-Docs.** Run `pnpm docs:archive <version>` in
   `Zero-Docs/website/` with a clean checkout before importing the next version. After updating
   the guides, run `pnpm import:zero /path/to/Zero` to refresh the records and API index.
2. **Synchronize versions and toolchain facts.** Match the root POM, child POMs (including
   `zero-database`, `zero-ultraft` and `zero-particle`), standalone examples, plugin descriptors and the benchmark dependency. Check the
   versions in both READMEs, the quick start, site guides and [compatibility policy](../COMPATIBILITY.md).
3. **Refresh the records.** Review the [public index](https://github.com/qianmo2233/Zero/blob/main/compatibility/api-index.json),
   [error catalog](error-codes/README.md), [rule inventory](architecture/rules.md),
   [structural debt ledger](https://github.com/qianmo2233/Zero/blob/main/docs/architecture/debt.md)
   and [current tree](architecture/current-tree.md). Record any breaking behavior in the
   [upgrade ledger](deprecation.md).
4. **Write the notes.** File `docs/releases/<version>.md` and update the two language versions of `migration/changes.mdx` and `migration/upgrade.mdx` in Zero-Docs. Verify the
   quick-start example, all five standalone samples, the benchmarks build and the site using the
   [contributor commands](../CONTRIBUTING.md) and `pnpm build` from the [site workflow](https://github.com/qianmo2233/Zero-Docs/blob/main/website/README.md).
5. **Run the release-equivalent gates.** Run `./mvnw -B -ntp clean verify -P relocation`. Review the
   `zero-paper` JAR, the optional `zero-database`, `zero-particle` and `zero-ultraft` JARs, all four flattened POMs, the sources and Javadoc
   jars, coverage and the structure report. Record real-server checks separately, including skips
   and the server builds used.
6. **Push the signed tag.** The [release workflow](https://github.com/qianmo2233/Zero/blob/main/.github/workflows/release.yml)
   is triggered by a signed annotated `v<version>` tag (or manual dispatch with that version). It
   verifies the tag with `git verify-tag` and the GPG key, compares the version to the POM, runs
   `clean verify -P relocation` and uses the matching Markdown release notes. A rerun can replace
   assets on an existing release, but only after publication and Central verification succeed.
7. **Publish and verify on Maven Central.** Missing Maven Central or signing credentials fail the
   release instead of skipping the deploy. After deployment the workflow waits for all four published
   POMs (`zero-paper`, `zero-database`, `zero-particle` and `zero-ultraft`) to appear on `repo1.maven.org` (up to ten minutes) before
   creating the GitHub release, then uploads all four artifacts' JARs, sources, Javadoc, POMs and
   `SHA256SUMS`; temporary GPG material and Maven settings are cleaned up. Check the release notes,
   JARs, POMs and `SHA256SUMS`, and confirm Central visibility separately.
8. **Confirm the remaining surfaces.** The CI supply-chain job publishes an SBOM and OSV report;
   Dependabot covers the Maven, examples, benchmarks and website manifests. Confirm that the docs
   workflow deployed the updated site and that `/docs` still opens the latest getting-started guide.
