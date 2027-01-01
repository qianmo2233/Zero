# ![Zero](docs/assets/zero.svg)

<div align="center">

**面向 Paper 与 Folia 的 Java 插件开发工具库**

[![持续集成][ci-badge]][ci]
[![Java 25][java-badge]][compat]
[![Paper 26.3][paper-badge]][compat]
[![支持 Folia][folia-badge]][folia]

[**English**](README.md) · [快速开始](#快速开始) · [已有插件](#接入已有插件) · [示例](#示例插件) · [API 参考][api] · [中文文档](https://qianmo2233.github.io/Zero-Docs/zh-CN/)

</div>

Zero 为 Minecraft 插件提供类型安全的命令、YAML 配置校验、多语言消息、菜单和数据存储。
每个插件都有独立的 `Zero` 实例，服主无需安装前置插件。

[自定义配方指南](docs/recipes.zh-CN.md)介绍了 Core 内建的 11 种原版配方，以及可选的 [Zero Ultraft](examples/zero-ultraft) 扩展提供的条件、动态产物和逐槽消耗规则。

> [!IMPORTANT]
> [0.11.0 仅在 GitHub 发布](https://github.com/qianmo2233/Zero/releases/tag/0.11.0)，未上传 Maven Central。
> 请先安装到本地 Maven 仓库，再通过 Maven Shade 打包进插件。

## 快速开始

输入 `/hello Alex`，服务器就会回复 **Hello, Alex!**。把下面的类和继承自 `ZeroPlugin` 的主类
放在同一个包里。Zero 会在启动时注册命令，把 `<name>` 绑定到方法参数，并自动生成帮助。
无需在 `plugin.yml` 中重复声明命令。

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

### 在 Paper 上运行

[HelloZero 教程][quickstart]把问候语移到 YAML 文件中，再用 Maven Shade 将 Zero 打进插件。
准备好 **JDK 25**、Python 3 和 `unzip`，在刚克隆的 Zero 仓库根目录执行以下命令，
即可[导出示例工程](scripts/quickstart.py)并打包。

```bash
./mvnw -pl :zero-paper -am install
python3 scripts/quickstart.py
unzip target/hello-zero.zip -d target
./mvnw -f target/hello-zero package
```

1. 关闭测试服，**只把** `target/hello-zero/target/hello-zero-1.0.0.jar` 放入 `plugins/`。
2. 启动 Paper，在控制台输入 `hello Alex`，或在游戏里输入 `/hello Alex`。
3. 试试 `/hello help`，看看 Zero 根据命令参数自动生成的用法说明。

<details>
<summary><strong>修改问候语，无需重新打包</strong></summary>

打开测试服的 `plugins/HelloZero/messages/en.yml`，修改问候语后重启 Paper。

```diff
 hello:
-  greeting: "<green>Hello, <name>!</green>"
+  greeting: "<gold>欢迎你，<name>！</gold>"
```

再次输入 `/hello Alex`，就能看到金色的 **欢迎你，Alex！** 如果想在这个工程上继续开发，
请先把 `target/hello-zero.zip` 解压到仓库外，以免 Maven 执行 `clean` 时清除 `target/` 下的改动。

</details>

> [!NOTE]
> [Zero **0.11.0**](CHANGELOG.md) 支持 Paper `26.3.build.258-stable` 及提供相同 Paper API 的 Folia 版本。
> 示例的 `plugin.yml` 声明了 `api-version: '1.21'`，这并不保证插件能在旧版服务端运行。
> 1.0 之前的公开 API 仍处于实验阶段，升级前请查看[兼容性说明][compat]。

## 接入已有插件

保留继承自 `JavaPlugin` 的主类即可。[Zero Plain][plain] 在 `onEnable()` 中先复制消息文件，
再显式注册一条命令和一个配置类，整个过程无需扫描包。

```java
var platform = PaperPlatform.create(this);
zero = Zero.builder(this, platform)
        .command(GreetCommand.class)
        .config(PlainConfig.class)
        .enable();
```

将实例保存在字段中，启用成功后记得在 `onDisable()` 中调用 `zero.close()`。
[PlainPlugin.java][plain-source] 展示了完整的启停流程。需要自动发现更多类时，可以再[开启包扫描][adoption]。

<details>
<summary><strong>Maven 依赖与打包方式</strong></summary>

Paper 和 Folia 共用 `dev.akinova:zero-paper:0.11.0`，Zero 会在启动时自动选择后端。
执行[快速开始](#快速开始)中的第一条命令，即可将当前版本安装到本地 Maven 仓库。

```xml
<dependency>
  <groupId>dev.akinova</groupId>
  <artifactId>zero-paper</artifactId>
  <version>0.11.0</version>
</dependency>
```

以下加载方式**三选一**，避免重复加载 Zero。

| 方式 | 配置方法 |
| --- | --- |
| [Maven Shade](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.zh-CN.md#使用-maven-shade-打包-zero-package-zero-with-maven-shade) | 保留默认编译作用域，把 `dev.akinova.zero` 重定位后打进插件 JAR。适合直接使用本地构建。 |
| [Paper libraries][libraries] | 将依赖作用域设为 `provided`，在 `plugin.yml` 的 `libraries` 下填写坐标。 |
| [Paper 插件加载器](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.zh-CN.md#使用-paper-插件加载器-paper-plugin-loader) | 将依赖作用域设为 `provided`，在 `paper-plugin.yml` 声明的加载器中解析坐标。 |

后两种方式都需要 Paper 能从服务端配置的仓库取得指定版本。Paper 有自己的缓存，
不会读取开发机的本地 Maven 仓库。Zero 本身不会下载依赖。

</details>

## Paper 与 Folia 调度

玩家进服时，可以先在玩家所属的线程上取出 UUID，再用 `async` 把数据库查询交给工作线程。
这里假设你编写的 `loadGreeting` 返回一条问候语，`thenOn` 会把发送消息的操作安排回玩家所属的线程。

```java
var id = player.getUniqueId();
zero.executors()
        .async(() -> loadGreeting(id))
        .thenOn(player, player::sendMessage);
```

```mermaid
flowchart LR
    read["async()"] --> send["thenOn(player, …)"]
    send -->|Paper| main["主线程"]
    send -->|Folia| region["玩家所在区域"]
    classDef work fill:#29295d,stroke:#898ad6,color:#fff
    classDef owner fill:#ffdfbd,stroke:#d78b64,color:#42243d
    class read,send work
    class main,region owner
```

如果回调执行前玩家已经离线，Zero 会跳过这次回调。修改方块时，请使用 `region(location)`。
在 Folia 上，全局线程不能随意访问玩家或区块。声明 `folia-supported: true` 前，请先检查[区域与实体的线程归属][folia]。

## 示例插件

在 Paper 测试服上运行 [Zero Demo][demo]，点击表中的命令名即可查看 Java 源码。

| 命令 | 在游戏里试一试 |
| :--- | :--- |
| [`/home`][home] | 用 `/home set base` 保存当前位置，输入 `/home tp ` 后按 <kbd>Tab</kbd> 补全地点名称。 |
| [`/shop`][shop] | 翻页浏览商店菜单，点击领取物品。 |
| [`/kit`][kit] | 用 `/kit save` 保存主手物品，重启服务器后用 `/kit give` 取回。 |
| [`/spawn`][spawn] | 三秒内连续执行两次，观察第二次的冷却提示。 |

Zero 默认用 JSON 存储数据。可选的 [Zero Database](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/database.zh-CN.md) 支持
SQLite、MySQL、PostgreSQL 和 MongoDB，并提供显式迁移机制。

[开发指南][guides] · [核心概念][concepts] · [实用配方](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/cookbook.md) · [启动排错][trouble] · [错误码](docs/error-codes/README.md) · [从 UltiTools 迁移](https://github.com/qianmo2233/Zero-Docs/blob/main/docs/migration/ultitools.md)

## 参与开发

使用 JDK 25 执行 `./mvnw -B -ntp clean verify`。
构建完成后，可以在 `zero-distribution/zero-paper/target/` 找到库 JAR 和 `structure-report.md`。

[贡献指南](CONTRIBUTING.md) · [构建与检查](PROJECT.md) · [仓库结构](docs/architecture/current-tree.md) · [文档地图](docs/README.md) · [文档站开发](https://github.com/qianmo2233/Zero-Docs/blob/main/website/README.md) · [更新日志](CHANGELOG.md) · [MIT 许可证](LICENSE)

[ci]: https://github.com/qianmo2233/Zero/actions/workflows/ci.yml
[ci-badge]: https://github.com/qianmo2233/Zero/actions/workflows/ci.yml/badge.svg?branch=main
[java-badge]: https://img.shields.io/badge/Java-25-ffba75?labelColor=29295d
[paper-badge]: https://img.shields.io/badge/Paper-26.3-9dcaff?labelColor=29295d
[folia-badge]: https://img.shields.io/badge/Folia-supported-aca9ff?labelColor=29295d
[compat]: COMPATIBILITY.md
[quickstart]: https://github.com/qianmo2233/Zero-Docs/blob/main/docs/quickstart.zh-CN.md
[api]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/api-reference/index.mdx
[adoption]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/getting-started/progressive-adoption.mdx
[folia]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/advanced/folia-and-regions.mdx
[guides]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/guides/index.mdx
[concepts]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/core-concepts/index.mdx
[trouble]: https://github.com/qianmo2233/Zero-Docs/blob/main/website/content/docs/zh-CN/%28latest%29/zero-core/getting-started/troubleshooting.mdx
[plain]: examples/zero-plain/README.md
[plain-source]: examples/zero-plain/src/main/java/com/example/zeroplain/PlainPlugin.java
[libraries]: examples/zero-demo-libraries/README.md
[demo]: examples/zero-demo/README.md
[home]: examples/zero-demo/src/main/java/com/example/zerodemo/HomeCommand.java
[shop]: examples/zero-demo/src/main/java/com/example/zerodemo/ShopCommand.java
[kit]: examples/zero-demo/src/main/java/com/example/zerodemo/KitCommand.java
[spawn]: examples/zero-demo/src/main/java/com/example/zerodemo/SpawnCommand.java
