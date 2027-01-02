# ![Zero](docs/assets/zero.svg)

<div align="center">

**A Java toolkit for Paper and Folia plugins**

[![CI][ci-badge]][ci]
[![Java 25][java-badge]][compat]
[![Paper 26.3][paper-badge]][compat]
[![Folia supported][folia-badge]][folia]

[**简体中文**](README.zh-CN.md) · [Quick start](#quick-start) · [Existing plugins](#existing-plugins) · [Examples](#examples) · [API reference][api] · [Docs](https://qianmo2233.github.io/Zero-Docs/)

</div>

Give your Minecraft plugin typed commands, validated YAML, localized messages, menus and persistent
data. Each plugin owns its own `Zero` instance. Server owners only install your plugin JAR.

[Custom recipes](https://qianmo2233.github.io/Zero-Docs/docs/guides/recipes/) use Core for native recipes and the optional [Zero Ultraft](examples/zero-ultraft) module for conditions, dynamic results and per-slot consumption.

[Scoped inventories](https://qianmo2233.github.io/Zero-Docs/docs/guides/scoped-inventories/) give players temporary kits or saved loadouts. When upgrading Ultraft, [enable automation](https://qianmo2233.github.io/Zero-Docs/docs/guides/machines/) for each recipe you want machines to use.

> [!IMPORTANT]
> [0.13.0 downloads and setup](https://github.com/qianmo2233/Zero/releases/tag/0.13.0) are available on GitHub only.
> This version is unavailable on Maven Central. Install locally and shade Zero into your plugin.

[Particle effects](https://qianmo2233.github.io/Zero-Docs/docs/guides/particles/) support single draws in Core. Add [Zero Particle](examples/zero-particle/README.md) for animation, collision handling and live editing.

## Quick start

Use JDK 25 and a Paper or Folia build listed in the [compatibility policy](COMPATIBILITY.md).
The sample descriptor declares `api-version: '1.21'`. Check server support separately.

[Install Zero][quickstart] · [Run your first plugin](https://qianmo2233.github.io/Zero-Docs/docs/getting-started/first-plugin/) · [HelloZero sources](examples/hello-zero)

## Existing plugins

Follow [incremental adoption][adoption]. Compare [Zero Plain][plain] to keep your JavaPlugin lifecycle,
then review [region scheduling][folia] before running on Folia.

## Examples

Run [Zero Demo][demo] on a Paper test server. Select a command to see its Java source.

| Command | Try it in game |
| :--- | :--- |
| [`/home`][home] | Save a location with `/home set base`. Type `/home tp ` and press <kbd>Tab</kbd> to suggest home names. |
| [`/shop`][shop] | Browse the pages of the shop menu and click an item to take it. |
| [`/kit`][kit] | Run `/kit save` with an item in your main hand. Restart the server and restore it with `/kit give`. |
| [`/spawn`][spawn] | Run the command twice within three seconds to see the cooldown message. |

Zero stores data in JSON by default. The optional [Zero Database](https://qianmo2233.github.io/Zero-Docs/docs/guides/data/backends/) library
adds SQLite, MySQL, PostgreSQL and MongoDB with explicit migrations.

[Guides][guides] · [Core concepts][concepts] · [Example projects](https://qianmo2233.github.io/Zero-Docs/docs/examples/) · [Troubleshooting][trouble] · [Error codes](https://qianmo2233.github.io/Zero-Docs/docs/troubleshooting/codes/) · [UltiTools migration](https://qianmo2233.github.io/Zero-Docs/docs/migration/ultitools/)

## Contributing

Run `./mvnw -B -ntp clean verify` with JDK 25. The library JAR and `structure-report.md` appear
in `zero-distribution/zero-paper/target/`.

[Contributing guide](CONTRIBUTING.md) · [Build checks](PROJECT.md) · [Repository map](docs/architecture/current-tree.md) · [Documentation](docs/README.md) · [Site development](https://github.com/qianmo2233/Zero-Docs/blob/main/website/README.md) · [Changelog](CHANGELOG.md) · [MIT license](LICENSE)

[ci]: https://github.com/qianmo2233/Zero/actions/workflows/ci.yml
[ci-badge]: https://github.com/qianmo2233/Zero/actions/workflows/ci.yml/badge.svg?branch=main
[java-badge]: https://img.shields.io/badge/Java-25-ffba75?labelColor=29295d
[paper-badge]: https://img.shields.io/badge/Paper-26.3-9dcaff?labelColor=29295d
[folia-badge]: https://img.shields.io/badge/Folia-supported-aca9ff?labelColor=29295d
[compat]: COMPATIBILITY.md
[quickstart]: https://qianmo2233.github.io/Zero-Docs/docs/getting-started/installation/
[api]: https://qianmo2233.github.io/Zero-Docs/docs/api/
[adoption]: https://qianmo2233.github.io/Zero-Docs/docs/getting-started/progressive-adoption/
[folia]: https://qianmo2233.github.io/Zero-Docs/docs/guides/folia/
[guides]: https://qianmo2233.github.io/Zero-Docs/docs/guides/
[concepts]: https://qianmo2233.github.io/Zero-Docs/docs/concepts/
[trouble]: https://qianmo2233.github.io/Zero-Docs/docs/troubleshooting/first-run/
[plain]: examples/zero-plain/README.md
[demo]: examples/zero-demo/README.md
[home]: examples/zero-demo/src/main/java/com/example/zerodemo/HomeCommand.java
[shop]: examples/zero-demo/src/main/java/com/example/zerodemo/ShopCommand.java
[kit]: examples/zero-demo/src/main/java/com/example/zerodemo/KitCommand.java
[spawn]: examples/zero-demo/src/main/java/com/example/zerodemo/SpawnCommand.java
