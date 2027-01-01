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

[Custom recipes](docs/recipes.md) use Core for native recipes and the optional [Zero Ultraft](examples/zero-ultraft) module for conditions, dynamic results and per-slot consumption.

> [!IMPORTANT]
> [0.11.0 downloads and setup](https://github.com/qianmo2233/Zero/releases/tag/0.11.0) are available on GitHub only.
> This version is unavailable on Maven Central. Install locally and shade Zero into your plugin.

## Quick start

Type `/hello Alex` and get **Hello, Alex!** Put this class in the same package as your
`ZeroPlugin` main class. Zero discovers the command at startup, binds `<name>` to a Java
parameter and generates help. Leave `commands` out of `plugin.yml`.

```java
@Command(name = "hello")
public final class HelloCommand {
    @Subcommand("<name>")
    public void hello(CommandSender sender,
                      @Arg("name") String name) {
        sender.sendMessage("Hello, " + name + "!");
    }
}
```

### Run it on Paper

The [HelloZero tutorial][quickstart] moves the greeting into a YAML file and bundles Zero with
Maven Shade. With **JDK 25**, Python 3 and `unzip`, [package the example](scripts/quickstart.py)
from the root of a fresh Zero checkout.

```bash
./mvnw -pl :zero-paper -am install
python3 scripts/quickstart.py
unzip target/hello-zero.zip -d target
./mvnw -f target/hello-zero package
```

1. Stop your test server. Copy **only** `target/hello-zero/target/hello-zero-1.0.0.jar` into `plugins/`.
2. Start Paper. Run `hello Alex` in the console or `/hello Alex` in game.
3. Try `/hello help` to see the usage that Zero generated from the route.

<details>
<summary><strong>Change the greeting without rebuilding</strong></summary>

Edit `plugins/HelloZero/messages/en.yml` on the server and restart Paper.

```diff
 hello:
-  greeting: "<green>Hello, <name>!</green>"
+  greeting: "<gold>Welcome, <name>!</gold>"
```

Run `/hello Alex` again. You should see **Welcome, Alex!** in gold. To keep developing the plugin,
extract `target/hello-zero.zip` outside this checkout first. Maven's `clean` removes `target/`.

</details>

> [!NOTE]
> [Zero **0.11.0**](CHANGELOG.md) targets Paper `26.3.build.258-stable` and Folia builds with the same Paper API.
> The sample's `api-version: '1.21'` in `plugin.yml` does not guarantee support for older servers.
> The public API is experimental before 1.0. Check [compatibility][compat] before upgrading.

## Existing plugins

Keep your `JavaPlugin` main class. [Zero Plain][plain] copies its message catalog, then registers
one command and one configuration model in `onEnable()`. This skips package scanning.

```java
var platform = PaperPlatform.create(this);
zero = Zero.builder(this, platform)
        .command(GreetCommand.class)
        .config(PlainConfig.class)
        .enable();
```

Store the instance in a field and call `zero.close()` in `onDisable()` if startup succeeded.
See [PlainPlugin.java][plain-source] for the full lifecycle or [add package scanning][adoption] later.

<details>
<summary><strong>Maven dependency and packaging options</strong></summary>

Paper and Folia both use `dev.akinova:zero-paper:0.11.0`. Zero selects the backend at startup.
The first command in the [quick start](#quick-start) installs this version locally.

```xml
<dependency>
  <groupId>dev.akinova</groupId>
  <artifactId>zero-paper</artifactId>
  <version>0.11.0</version>
</dependency>
```

Choose **one** way to put Zero on the plugin classpath.

| Method | How Zero reaches the server |
| --- | --- |
| [Maven Shade](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.md#package-zero-with-maven-shade) | Keep compile scope and relocate `dev.akinova.zero` inside your plugin JAR. This works with a local build. |
| [Paper libraries][libraries] | Set scope to `provided` and list the coordinate under `libraries` in `plugin.yml`. |
| [Paper plugin loader](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.md#paper-plugin-loader) | Set scope to `provided` and resolve the coordinate in the loader declared in `paper-plugin.yml`. |

For both server-side options, Paper needs a repository that serves the exact version. It uses
its own cache. Zero itself never downloads dependencies.

</details>

## Paper and Folia

When a player joins, capture their UUID on the player's thread. Here, your `loadGreeting`
function reads a string from a database on a worker thread. `thenOn` schedules the reply on
the thread that owns the player.

```java
var id = player.getUniqueId();
zero.executors()
        .async(() -> loadGreeting(id))
        .thenOn(player, player::sendMessage);
```

```mermaid
flowchart LR
    read["async()"] --> send["thenOn(player, …)"]
    send -->|Paper| main["Main thread"]
    send -->|Folia| region["Player's region"]
    classDef work fill:#29295d,stroke:#898ad6,color:#fff
    classDef owner fill:#ffdfbd,stroke:#d78b64,color:#42243d
    class read,send work
    class main,region owner
```

If the player leaves before delivery, Zero skips the callback. For block changes, use
`region(location)`. On Folia, the global thread cannot access arbitrary players or chunks.
Review [region ownership][folia] before declaring `folia-supported: true`.

## Examples

Run [Zero Demo][demo] on a Paper test server. Select a command to see its Java source.

| Command | Try it in game |
| :--- | :--- |
| [`/home`][home] | Save a location with `/home set base`. Type `/home tp ` and press <kbd>Tab</kbd> to suggest home names. |
| [`/shop`][shop] | Browse the pages of the shop menu and click an item to take it. |
| [`/kit`][kit] | Run `/kit save` with an item in your main hand. Restart the server and restore it with `/kit give`. |
| [`/spawn`][spawn] | Run the command twice within three seconds to see the cooldown message. |

Zero stores data in JSON by default. The optional [Zero Database](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/database.md) library
adds SQLite, MySQL, PostgreSQL and MongoDB with explicit migrations.

[Guides][guides] · [Core concepts][concepts] · [Cookbook](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/cookbook.md) · [Troubleshooting][trouble] · [Error codes](docs/error-codes/README.md) · [UltiTools migration](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/migration/ultitools.md)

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
[quickstart]: https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.md
[api]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/api-reference/index.mdx
[adoption]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/getting-started/progressive-adoption.mdx
[folia]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/advanced/folia-and-regions.mdx
[guides]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/guides/index.mdx
[concepts]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/core-concepts/index.mdx
[trouble]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/en/%28latest%29/zero-core/getting-started/troubleshooting.mdx
[plain]: examples/zero-plain/README.md
[plain-source]: examples/zero-plain/src/main/java/com/example/zeroplain/PlainPlugin.java
[libraries]: examples/zero-demo-libraries/README.md
[demo]: examples/zero-demo/README.md
[home]: examples/zero-demo/src/main/java/com/example/zerodemo/HomeCommand.java
[shop]: examples/zero-demo/src/main/java/com/example/zerodemo/ShopCommand.java
[kit]: examples/zero-demo/src/main/java/com/example/zerodemo/KitCommand.java
[spawn]: examples/zero-demo/src/main/java/com/example/zerodemo/SpawnCommand.java
