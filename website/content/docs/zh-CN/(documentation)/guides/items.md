---
title: "物品"
description: "构建可复用的 ItemSpec，渲染本地化图标，并安全保存物品数据。"
---

`ItemSpec` 是一个不可变的物品描述，包含材质、数量、名称、描述、常用数据组件和可选标记。创建一次后可为不同玩家重复使用，需要交给服务端时再渲染为 `ItemStack`，也可以从物品堆中读取描述。

本指南会创建商店图标、添加数据组件、跨重启保存物品，并说明两个常见陷阱：修改共享 `ItemStack`，以及没有 `Messages` 实例就渲染目录键。

## 1. 构建物品

```java
ItemSpec icon = Items.builder(Material.DIAMOND)
        .name(Text.parsed("<aqua>Diamond"))
        .lore(Text.plain("Right-click to buy."), Text.plain("Price: 50 coins"))
        .amount(1)
        .build();
```

`ItemSpec` 不可变。builder 方法会修改并返回 builder，调用 `build()` 后得到冻结的描述。可以使用 `icon.toBuilder().amount(2).build()` 派生新描述，不会影响原描述。

| Builder 方法 | 含义 |
| --- | --- |
| `builder(Material)` | 创建描述；传入非物品材质（例如 `AIR`）会被拒绝 |
| `amount(int)` | 堆叠数量，1 至 99 |
| `name(Text)` | 显示名称 |
| `lore(Collection<Text>)` / `lore(Text...)` | 替换描述行 |
| `addLore(Text...)` | 追加描述行 |
| `glow()` / `glint(Boolean)` | 设置光效覆盖；`glint(false)` 显式关闭 |
| `enchant(Enchantment, int)` / `enchantments(Map)` | 设置 `minecraft:enchantments` 组件 |
| `tooltipHidden(boolean)` / `hiddenComponents(...)` | 隐藏整条提示框或指定组件 |
| `customModelData(Integer)` | 旧版自定义模型数据；设置时清除现代组件 |
| `customModelDataComponent(CustomModelData)` | 现代自定义模型数据（float、flag、string、color）；设置时清除旧版值 |
| `marker(String)` | 写入物品堆的插件标记 |
| `component(type, value)` | 设置受控的有值组件 |
| `flag(type)` | 设置受控的 `unbreakable` 标记 |
| `data(type, value)` / `data(type)` | 设置允许列表外的任意组件 |
| `remove(type)` / `reset(type)` | 移除组件或恢复材质原型值 |
| `build()` | 冻结描述 |

## 2. 渲染

```java
ItemStack stack = zero.items().render(icon);
```

`zero.items()` 是插件作用域的渲染器：无 viewer 与带 viewer 的两个重载都使用插件标记，且无 viewer 时用回退语言解析目录键。传入 viewer 后会按该玩家语言解析目录文本：

```java
ItemStack localized = zero.items().render(icon, player);
```

没有 `Zero` 实例时可使用静态帮助方法：

```java
ItemStack stack = Items.render(spec);                    // default marker, no catalog keys
ItemStack localized = Items.render(spec, messages, player);
ItemStack scoped = Items.render(spec, marker);           // a plugin-scoped marker
```

`Items.render(spec)` 不会解析 `Text.key` 或 `Text.of`。名称或描述行使用目录键时，应通过 `Messages` 渲染，或使用 `zero.items()`（其两条重载都使用插件标记）。

## 3. 文本、描述与本地化

```java
ItemSpec kit = Items.builder(Material.CHEST)
        .name(Text.of(messages.key("kit.name"), Arg.string("name", "Starter")))
        .addLore(Text.parsed("<gray>Contains:"))
        .addLore(Text.plain("- 1 diamond sword"))
        .addLore(Text.of(messages.key("kit.expires"), Arg.number("days", 7)))
        .build();
```

- `Text.plain` 不解析格式，适用于用户输入和普通字面文本。
- `Text.parsed` 用于可信的 MiniMessage 模板。
- `Text.of(key, args...)` 在渲染时使用 viewer 的语言解析，参数也会随文本保留，因此同一名称或描述可针对不同玩家本地化。
- `lore(...)` 替换整个列表，`addLore(...)` 追加内容。链式调用时只使用一次 `lore`，然后继续使用 `addLore`。

## 4. 数据组件

现代 Paper 用数据组件取代物品 NBT，因此 `ItemSpec` 直接建模常用组件。类型化字段会写入 JSON 快照，并由 `Items.read` 回读。`glint()` 返回渲染后实际生效的光效覆盖：先看类型化 `glint(...)`，再看受控 `component(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, ...)`，再看原始 `data(...)`，最后由 `remove`/`reset` 清除：

| 类型化字段 | Builder | 组件 |
| --- | --- | --- |
| `glint()` | `glint(Boolean)`、`glow()` | `minecraft:enchantment_glint_override` |
| `enchantments()` | `enchant(...)`、`enchantments(Map)` | `minecraft:enchantments` |
| `tooltipHidden()` / `hiddenComponents()` | `tooltipHidden(...)`、`hiddenComponents(...)`、`addHiddenComponent(...)` | `minecraft:tooltip_display` |
| `customModelDataComponent()` | `customModelDataComponent(...)` | `minecraft:custom_model_data` |
| `customModelData()` | `customModelData(Integer)`（旧版） | `minecraft:custom_model_data` |

`customModelData(Integer)` 与 `customModelDataComponent(CustomModelData)` 描述同一个组件且互斥：设置一个会清除另一个（传 null 只清除自身），因此描述中最多只有一个。读取同时包含两者的快照时，现代组件优先。非有限模型浮点值（`NaN`、`+/-Infinity`）会被 builder 和快照编码器拒绝，不会写出非法 JSON。

```java
ItemSpec blade = Items.builder(Material.DIAMOND_SWORD)
        .enchant(Enchantment.SHARPNESS, 5)
        .glint(true)
        .tooltipHidden(false)
        .addHiddenComponent(DataComponentTypes.ATTRIBUTE_MODIFIERS)
        .customModelDataComponent(
                CustomModelData.customModelData().addString("blade").build())
        .build();
```

受控列表覆盖其余可移植组件：

| 允许的有值组件 | Key |
| --- | --- |
| 最大堆叠数量 | `minecraft:max_stack_size` |
| 最大耐久 | `minecraft:max_damage` |
| 当前损伤 | `minecraft:damage` |
| 光效覆盖 | `minecraft:enchantment_glint_override` |
| 物品模型 | `minecraft:item_model` |
| 提示框样式 | `minecraft:tooltip_style` |

唯一允许的 flag 是 `minecraft:unbreakable`。下面示例使用 `io.papermc.paper.datacomponent.DataComponentTypes`：

```java
ItemSpec sword = Items.builder(Material.DIAMOND_SWORD)
        .name(Text.parsed("<gold>Blade"))
        .flag(DataComponentTypes.UNBREAKABLE)
        .component(DataComponentTypes.MAX_DAMAGE, 500)
        .build();
```

`component` 和 `flag` 会拒绝允许列表以外的类型。属性、药水内容、旗帜图案等其他组件使用 `data(...)`：

```java
ItemSpec attributed = Items.builder(Material.DIAMOND_SWORD)
        .data(DataComponentTypes.ATTRIBUTE_MODIFIERS, modifiers)
        .build();
```

原始组件会在类型化与受控组件之后应用，但**不会**写入 JSON 快照。`Items.read(stack)` 读回的描述不包含这些组件，因此每次渲染都要重新添加。类型化与受控字段可以安全进入快照，原始组件功能更强但不持久化。

渲染优先级依次为：`ItemMeta` 名称/描述/旧版自定义模型数据、类型化字段、受控组件、原始组件，最后是 `remove`/`reset`；后阶段覆盖前阶段。`remove(type)` 对应 `ItemStack#unsetData`，可去掉原版默认值与属性；`reset(type)` 对应 `ItemStack#resetData`，恢复材质原型值：

```java
ItemSpec plainSword = Items.builder(Material.DIAMOND_SWORD)
        .remove(DataComponentTypes.ATTRIBUTE_MODIFIERS)
        .build();
```

同一描述内的 builder 调用也遵循「最后一次写入生效」：设置组件会清除同 key 的 `remove`/`reset`
记录，而后续 `remove`/`reset` 会清除该 key 的类型化字段与受控/原始条目。空值形式同样适用：
`glint(null)`、`enchantments(Map.of())`、`tooltipHidden(false)`、`hiddenComponents(List.of())`、
`customModelData(null)` 与 `customModelDataComponent(null)` 都会清除先前的移除/重置记录。

### 快照格式与限制

JSON 快照包含 `"version": 1`。缺少版本的快照按 v1 读取；版本不是整数或大于 1 会使快照无效。已知字段会被严格校验：JSON 类型错误，或整数字段出现小数，会使整个快照无效并且 `Items.read` 返回空 Optional。未知 key 与未知注册表 key 仍会被跳过以保持前向兼容。为低成本拒绝恶意或损坏输入，物品 codec 最多接受 64 层嵌套与 1 MiB JSON 输入，超出任一项即视为坏快照。

`Items.builder(Material)` 会以 `IllegalArgumentException` 拒绝非物品材质（例如 `Material.AIR`），`Items.read(new ItemStack(Material.AIR))` 返回空 Optional。解析注册表组件需要运行中的服务端，因此与其他物品堆操作一样，请在全局线程读取已渲染的物品堆。

`ItemSpec.allowedComponent(key)` 根据 key 返回组件类型，不存在时返回 `null`。Key 使用 `minecraft:` 前缀。

## 5. 标记和读回物品

标记是写入持久化数据的短字符串，用于识别插件拥有的物品：

```java
ItemSpec shopIcon = Items.builder(Material.EMERALD)
        .name(Text.parsed("<green>Buy diamond"))
        .marker("shop:buy-diamond")
        .build();

ItemMarker marker = ItemMarker.forPlugin(zero.plugin());
ItemStack stack = zero.items().render(shopIcon, player);
Optional<ItemSpec> read = Items.read(stack, marker);
Optional<String> action = marker.readFrom(stack);
```

读取时要使用生成此物品的 renderer 对应的键：

| 渲染调用 | 读取描述 | 读取可选标记字符串 |
| --- | --- | --- |
| `zero.items().render(spec)` | `Items.read(stack, marker)` | `marker.readFrom(stack)` |
| `zero.items().render(spec, player)` | `Items.read(stack, marker)` | `marker.readFrom(stack)` |
| `Items.render(spec, marker)` | `Items.read(stack, marker)` | `marker.readFrom(stack)` |
| `Items.render(spec)` | `Items.read(stack)` | `ItemMarker.read(stack)` |
| `Items.render(spec, messages, player)` | `Items.read(stack)` | `ItemMarker.read(stack)` |

两个键的用途不同。UltiShop 使用 `ultishop:item_spec` 保存 JSON 快照，使用 `ultishop:item_marker` 保存可选标签。标签必须符合 `[A-Za-z0-9_.:-]{1,64}`。省略标签仍会生成可读快照。`zero.items()` 的两条重载共享插件标记，因此 `zero.items().render(spec)` 与 `zero.items().render(spec, player)` 都用同一个 `ItemMarker.forPlugin(plugin)` 读回；静态 `Items.render(spec)` 仍使用默认标记。快照键缺失或无效时 `Items.read` 返回空 Optional。有效快照表示原始描述，即使物品堆之后被修改也不变。快照会保存类型化字段和受控组件；用 `data(...)` 添加的组件只在渲染时应用，不进入快照。`remove`/`reset` 按 key 记录，`Items.read` 会返回相同的 `removedComponents()` / `resetComponents()`。

## 6. 保存任意物品堆

对于玩家获得的物品，而不是由插件构建的描述，可使用编解码器：

```java
String encoded = Items.encode(stack);       // Base64 of Paper's versioned NBT bytes
ItemStack restored = Items.decode(encoded);
```

- `encodeAll` / `decodeAll` 处理 `ItemStack[]`。
- `isEncoded` 会尝试解码单个物品。如果随后还需要解码结果，不要重复解码。
- 负载由 Minecraft 版本化，而不是 Zero。它可在服务端版本间迁移，但不是跨服务端协议，也不应由其他工具解析。
- 可把字符串保存在数据列中，例如 `@Column("item") private String item;`，读取后再解码。
- 目录构建的图标不应使用 `encode`。保存 `ItemSpec` 和标记更小、更可读，也可本地化。

## 7. 在菜单中使用物品

菜单按钮 `Button` 使用 `ItemSpec` 描述图标。平台在菜单打开时为当前玩家渲染该图标。

```java
Button buy = Button.of(
        Items.builder(Material.DIAMOND)
                .name(Text.of(messages.key("shop.buy-name"), Arg.number("price", 50)))
                .build(),
        player -> shops.buy(player, Material.DIAMOND, 1));
```

菜单图标应使用描述而非物品堆。相同描述可以供不同玩家复用，并按 viewer 重新渲染。如果需要玩家专属描述，应在点击处理器或菜单工厂中创建，不要在模块加载时只创建一次。

## 8. 常见错误

| 现象 | 原因 | 修复 |
| --- | --- | --- |
| 名称显示为 `ultishop:shop.name` | 使用目录键的 `Text` 未通过 `Messages` 渲染 | 调用 `zero.items().render(spec, viewer)` 或 `Items.render(spec, messages, viewer)` |
| 后续 `lore(...)` 后描述消失 | `lore` 会替换列表 | 初次 `lore` 后使用 `addLore` |
| `Items.read` 总是为空 | 快照缺失、无效或键不一致 | 使用相同 `ItemMarker` 渲染并读取 |
| `Items.read` 后组件消失 | 该组件通过 `data(...)` 添加，不进入快照 | 改用类型化字段或受控组件，或在每次渲染时重新应用 |
| `component` 抛出 `IllegalArgumentException` | 类型不在允许列表中 | 原始组件使用 `data(...)` |
| 物品被共享或重复修改 | 多名玩家共用一个可变 `ItemStack` | 保存 `ItemSpec`，每次单独渲染 |
| `encode` 内容随版本变化 | NBT 由服务端版本管理 | 把它视作不透明的持久化数据 |

## 9. 验证

1. 为两位语言不同的玩家渲染同一描述，名称和描述行应各自本地化。
2. 把物品放入箱子，重启后使用相同标记读回。
3. 读取无关物品应得到 `Optional.empty()`。没有标签的已渲染描述仍应可往返。
4. 渲染带 `enchant(...)`、`glint(false)`、隐藏 tooltip 组件和现代自定义模型数据的描述，再用相同标记读回：所有类型化字段都应相等。
5. 用 `data(...)` 添加组件后从快照重新渲染，该组件会消失。请在自己的代码中记录这一行为。
6. 将含 `<red>` 的玩家名称传给 `Text.plain` 或 `Arg.string`，它不能改变物品颜色。
7. 编码和解码带 NBT 的物品，比较业务依赖的组件。

## 10. 后续阅读

- [菜单与对话框](./menus-and-dialogs.md)：按钮和分页图标。
- [消息](./messages.md)：本地化名称和描述。
- [物品 API 参考](../../api-reference/items.mdx)：完整 builder 和 codec。
