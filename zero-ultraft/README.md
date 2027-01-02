# Zero Ultraft · 设备绑定与自动合成

适用于同时使用同版本 `zero-paper` 和 `zero-ultraft` 的 Paper / Folia 插件。Ultraft 是可选依赖库，需要由插件安装扩展。基础 `Recipes` 的注册方式保持不变。

## 升级已有配方

**所有 Ultraft 配方默认禁止自动合成，包括旧配方。** 不需要自动化的配方可保持原样。需要自动化的配方，在 `.build()` 前加上 `.automation(m -> {})`，或在该分支配置额外条件和机器产物。玩家在工作台上的合成规则保持原样。

也可以按设备类型对普通配方开启自动化。型号设置优先于方块类型设置。声明过 `requirePlayer` 或 `playerResult` 的配方仍须逐条显式开启。若要拒绝设备默认允许的配方，调用 `.denyAutomation()`。最后一次设置机器分支的调用生效。

## 安装和识别设备

只使用声明式绑定时，原来的 `builder.recipeExtension(Ultraft.extension())` 仍然可用。需要运行时增删绑定、配置默认值或解析自定义型号时，保留一个插件自己的 `Ultraft` 实例。下面是 `ZeroPlugin` 的成员和配置方法示例。

```java
private final Ultraft machines = Ultraft.machines();

@Override
protected void configure(ZeroBuilder builder) {
    var modelTag = Pdc.Key.of(this, "machine_model", PersistentDataType.STRING);
    machines.automationDefault(Material.FURNACE, true)
            .modelResolver((location, data) ->
                    data.get(modelTag).map(NamespacedKey::fromString).orElse(null));
    builder.recipeExtension(machines);
}
```

可通过 `machines.automationDefault(pressKey, false)` 覆盖特定型号的默认值。若已有业务 ID，配置 `machines.idResolver((location, data) -> ...)`，返回稳定且唯一的非空字符串。返回 `null` 时使用框架生成并保存到方块 PDC 的 UUID。型号解析器返回 `null` 代表普通设备。

## 按型号声明配方

在全局线程注册。示例中的 `permissions` 是插件自己的权限服务，`pressKey` 是插件设置的型号键。

```java
var pressKey = new NamespacedKey(this, "press");
var spec = Ultraft.shapeless()
        .ingredient(Material.IRON_INGOT).consume(2)
        .ingredient(Material.REDSTONE)
        .result(Material.HEAVY_WEIGHTED_PRESSURE_PLATE)
        .bindModel(pressKey)
        .requirePlayer(player -> player.hasPermission("factory.manual"))
        .automation(m -> m.require(ctx ->
                permissions.canCraft(ctx.machine(), ctx.recipeKey())))
        .build();
var handle = zero.recipes().register("iron_plate", spec);
```

上例从同一个格子扣除两个铁锭。玩家合成时检查 `factory.manual`。自动合成时只调用通用条件和机器分支，`ctx.player()` 为空，不查找放置者。机器分支没有单独声明产物时使用通用产物。通用条件、产物和消耗回调在两种路径上都要能安全运行。

| 绑定方式 | 匹配范围 |
| --- | --- |
| `.bindType(Material.CRAFTER)` | 所有红石合成器，包含自定义型号。 |
| `.bindModel(pressKey)` | 由型号解析器识别出的压缩机。 |
| `.bindInstance(id)` | 指定 UUID 或字符串 ID 的单台机器。 |
| `.boundInstancesOnly()` | 只匹配已声明或运行时绑定的实例。没有实例绑定时拒绝自动使用。 |

多次声明的绑定可以任选其一匹配。仅限实例模式不能与类型、型号绑定混用。绑定本身不会开启自动化。

## 按实例动态绑定

插件首次注册 Ultraft 配方后，可在机器所属区域线程上操作已加载的方块。先在全局线程获取 `handle.key()`，再将配方键传给区域任务。需要控制哪些机器可用时，注册配方时使用 `.boundInstancesOnly()`。对通用配方调用 `bind` 只会提高该机器的匹配优先级，其他设备仍按原声明匹配。

```java
String id = machines.machineId(location);
boolean added = machines.bind(location, id, recipeKey);
Set<NamespacedKey> saved = machines.bindings(location);

// 在后续的解绑操作中使用最初保存的 ID，防止误操作新机器。
boolean removed = machines.unbind(location, id, recipeKey);
```

重复操作返回 `false`。预期 ID 不同、区块未加载或调用线程不正确时，操作会失败。只按当前位置操作时可省略 ID。查询返回的只读集合只包含运行时绑定，不包含构建器中的声明。显式解绑不改变声明式规则。

运行时绑定与实例 ID 保存在插件自己的 PDC 命名空间中。重启后恢复。注销配方时关联暂停，同键重新注册后按新规则重新校验。若永久撤销，请显式解绑。原地更换方块不会把旧实例的关联转给新机器。自定义 ID 的唯一性与稳定性由插件负责。

## 匹配与提交

1. 检查设备适用的配方类别、原料布局和数量。按单台实例、自定义型号、原版设备类型、未绑定的通用配方排序。同一配方多次命中只计一次。
2. 明确绑定的配方匹配时优先于原版或其他插件的结果。没有明确匹配时保留原有处理路径。若 Paper 恰好优先选中属于其他设备的 Ultraft 配方，框架可恢复已识别的等价静态原生布局。
3. 最高层级命中多条不同配方、未获自动化授权或机器权限不足时停止。保留原料，不降级，也不回退到外部配方。
4. 熔炉、高炉、烟熏炉、营火和酿造台在开始时记录设备、配方版本与原料，完成前复核。替换配方、解除必要绑定或撤销权限会使本次加工失效。下一轮重新计时，不能沿用旧进度。

在 `ctx.automated()` 为真时，可读取 `machine()`、`machineType()`、`machineModel()`、`machineLocation()` 和 `recipeKey()`。位置是副本。权限和材料回调可能执行多次，需保持无副作用，不在回调中扣费、修改库存或跨区访问方块。

## 设备边界

- 红石合成器沿用原有的容器投递和禁用槽保护。跨区域目标无法安全访问时停止。
- 熔炼记录按选中的配方结算。Paper 在触发开始事件之前会检查原生产物能否进入输出槽，连续加工不同产物时可能需要先取走旧产物。已点燃的燃料可能继续燃烧。
- 营火独立记录各槽。完成事件没有槽号，无法确认唯一到时槽位时退回原料。通过代码直接填入槽位时要考虑原生启动事件是否触发。
- 酿造台按瓶选方，整批只扣一次药材。共享药材消耗不一致或受管瓶位未通过校验时，整批停止。Paper 的酿造事件没有配方键，无法单靠事件区分原料与产物完全相同的外部配方。
- 处理范围以 Paper 实际触发的设备事件为准。其他监听器提前取消的事件不会被重新开启。不同插件各自安装的扩展使用各自的配方表和 PDC。
