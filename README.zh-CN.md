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

[自定义配方指南](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/recipes/)介绍了 Core 内建的 11 种原版配方，以及可选的 [Zero Ultraft](examples/zero-ultraft) 扩展提供的条件、动态产物和逐槽消耗规则。

用[作用域背包](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/scoped-inventories/)为玩家发放临时装备或保存独立背包。升级 Ultraft 后，需为允许机器使用的配方[开启自动合成](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/machines/)。

> [!IMPORTANT]
> [0.13.0 仅在 GitHub 发布](https://github.com/qianmo2233/Zero/releases/tag/0.13.0)，未上传 Maven Central。
> 请先安装到本地 Maven 仓库，再通过 Maven Shade 打包进插件。

[粒子效果](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/particles/)支持用 Core 绘制静态图形。需要动画、碰撞检测或实时编辑时，可参考 [Zero Particle 示例](examples/zero-particle/README.md)。

## 快速开始

使用 JDK 25 和与 [兼容性说明](COMPATIBILITY.md) 一致的 Paper 或 Folia。示例描述文件声明 `api-version: '1.21'`，实际支持范围请以兼容性说明为准。

[安装依赖][quickstart] · [运行第一个插件](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/getting-started/first-plugin/) · [HelloZero 源码](examples/hello-zero)

## 接入已有插件

从[渐进式接入][adoption]开始。可对照 [Zero Plain][plain] 保留现有 JavaPlugin 生命周期，再按需接入[区域调度][folia]。

## 示例插件

在 Paper 测试服上运行 [Zero Demo][demo]，点击表中的命令名即可查看 Java 源码。

| 命令 | 在游戏里试一试 |
| :--- | :--- |
| [`/home`][home] | 用 `/home set base` 保存当前位置，输入 `/home tp ` 后按 <kbd>Tab</kbd> 补全地点名称。 |
| [`/shop`][shop] | 翻页浏览商店菜单，点击领取物品。 |
| [`/kit`][kit] | 用 `/kit save` 保存主手物品，重启服务器后用 `/kit give` 取回。 |
| [`/spawn`][spawn] | 三秒内连续执行两次，观察第二次的冷却提示。 |

Zero 默认用 JSON 存储数据。可选的 [Zero Database](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/data/backends/) 支持
SQLite、MySQL、PostgreSQL 和 MongoDB，并提供显式迁移机制。

[开发指南][guides] · [核心概念][concepts] · [实战案例](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/examples/) · [启动排错][trouble] · [错误码](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/troubleshooting/codes/) · [从 UltiTools 迁移](https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/migration/ultitools/)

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
[quickstart]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/getting-started/installation/
[api]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/api/
[adoption]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/getting-started/progressive-adoption/
[folia]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/folia/
[guides]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/guides/
[concepts]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/concepts/
[trouble]: https://qianmo2233.github.io/Zero-Docs/zh-CN/docs/troubleshooting/first-run/
[plain]: examples/zero-plain/README.md
[demo]: examples/zero-demo/README.md
[home]: examples/zero-demo/src/main/java/com/example/zerodemo/HomeCommand.java
[shop]: examples/zero-demo/src/main/java/com/example/zerodemo/ShopCommand.java
[kit]: examples/zero-demo/src/main/java/com/example/zerodemo/KitCommand.java
[spawn]: examples/zero-demo/src/main/java/com/example/zerodemo/SpawnCommand.java
