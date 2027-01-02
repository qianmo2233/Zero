# Zero Particle

在玩家脚下画一次圆环只需要 Core。要让圆环跟随玩家、参与动画或影响命中判定，再引入 Zero Particle。

Core can draw a ring once. Add Zero Particle for continuous motion, composition, simulation and live editing.

## Run the example · 运行示例

From the Zero source checkout, build with JDK 25. Use `zero-paper` and `zero-particle` 0.13.0 together.

在 Zero 仓库根目录用 JDK 25 编译。示例同时使用 0.13.0 版的 `zero-paper` 和 `zero-particle`。

```sh
./mvnw -B -ntp clean install
./mvnw -B -ntp -f examples/zero-particle/pom.xml clean package
```

Install only `examples/zero-particle/target/particle-demo-1.0.0.jar` on a test server. Run `/particle-smoke` as a player to see a fire ring, a rising spiral and an icy vortex. From the console, the command checks completion, an unloaded boundary and cancellation. The isolated smoke script adds a distant target fixture.

只把上面的示例插件放进测试服的 `plugins` 目录。玩家执行 `/particle-smoke` 可看到火圈、升起的螺旋和冰霜漩涡。控制台执行时会检查播放结束、未加载区块及取消行为。仓库的独立测试脚本还会创建远处的靶标。

## One draw · 单次绘制

```java
import static dev.akinova.zero.api.particle.Particles.*;
import static org.bukkit.Particle.*;

var fx = zero.particles();
var halo = ring(FLAME).radius(2).samples(36);
fx.play(center, halo);
fx.play(player, sphere(END_ROD).radius(1.5).viewers(player));
fx.play(center, point(DUST).color(org.bukkit.Color.AQUA).count(8).spread(0.2));
fx.play(center, line(HEART, 0, 3, 0).samples(16));
```

Use `zero-paper` alone for this section. A line takes an offset from the anchor. `samples` controls point count, `count` particles per point. Pick `viewers(...)` or `range(blocks)` to override the default audience. A range query must fit in the owning region. An entity anchor supplies its location at drawing time. It does not limit the audience.

以上只需要 Core。线段终点相对锚点计算。采样点数与每点粒子数独立，单次绘制上限为 65,536 颗。实体参数决定发射位置，指定观看者可用 `viewers(...)`。距离筛选范围必须位于当前区域内。

## Vanilla command text · 原版指令文本

Pass a single Java Edition 26.3 `particle` command to `play` or use `Particles.fromCommand(text)` to obtain a reusable `Shape`. The slash and `minecraft:` prefix are optional. The parser reads particle arguments only. It never dispatches a command. Use the server context for item and block data.

可以直接播放一条 Java 版 26.3 的 `particle` 指令，也可以用 `Particles.fromCommand(text)` 获得可复用的 `Shape`。开头的斜杠和 `minecraft:` 可省略。解析器只读取粒子参数，不执行服务器命令。带方块和物品的指令请在服务端上下文解析。

```java
fx.play(player, "/particle minecraft:heart ^ ^1 ^2 0 0 0 0 1 normal @s");

var sparks = fromCommand(
    "particle minecraft:dust{color:[1.0,0.25,0.0],scale:1.2} ~ ~1 ~ .25 .5 .25 0 12 force @a");
fx.play(center, sparks);
fx.play(player, sparks.count(24).viewers(player));
```

The anchor supplies the world, location and rotation at playback. Use `~` for relative coordinates or three `^` values for left, up and forward. Absolute X and Z integers select block centers. A count of zero is preserved for directional particles. Supported data includes dust, transitions, colors, blocks, items, trails and block vibrations. Only one command is accepted. Invalid syntax raises `IllegalArgumentException`.

Use a player anchor for `@s`. For entity anchors, Paper resolves filtered selectors. With a location, use a name, UUID, `@a`, `@p`, `@r`, or an integer upper distance bound such as `@a[distance=..16]`. Nearest and random player selection with a location is restricted to the owning region on Folia. A location has no `@s` recipient. `viewers(...)` or `range(...)` overrides the command audience. For user-provided text, restrict recipients and counts in the plugin.

播放时才读取锚点的世界、位置和朝向。`~` 表示相对坐标，三个 `^` 依次表示向左、向上和向前。绝对 X、Z 整数取方块中心。`count=0` 保留定向发射语义。支持粉尘、渐变、颜色、方块、物品、轨迹和方块振动等数据。一次只接受一条指令，语法错误会抛出 `IllegalArgumentException`。

用玩家作为锚点时，`@s` 指向该玩家。实体锚点的复杂选择器交给 Paper 解析。位置锚点支持玩家名、UUID、`@a`、`@p`、`@r` 以及 `@a[distance=..16]` 这类整数距离上限。在 Folia 上，位置锚点的最近和随机玩家限定在所属区域。位置锚点没有 `@s` 接收者。可用 `viewers(...)` 或 `range(...)` 覆盖原受众。若文本来自玩家，插件应限制接收者和数量。

## Animation · 动画

Use the [example POM](pom.xml) to shade and relocate both libraries together. In [configure](src/main/java/com/example/particles/ParticleDemo.java) register `builder.particleExtension(ZeroParticle.extension())`. The first animated play initializes the engine. Static drawing and constructing a description do not initialize it.

按示例 POM 同时打包并重定位两个库。在配置阶段显式注册扩展。首次播放高级效果才创建引擎。下文沿用前面的静态导入，另加 `import static dev.akinova.zero.particle.ZeroParticle.*;`。

```java
fx.play(player, repeat(sparks).everyTicks(4).durationTicks(40));

var charge = parallel(
    repeat(halo).everyTicks(2).durationTicks(20),
    spiral(END_ROD).durationTicks(20));
var bolt = projectile(SOUL_FIRE_FLAME)
    .seekTarget(target)
    .onBlockHit(bounce(0.7))
    .onEntityHit(burst(SNOWFLAKE), hit -> skill.onImpact(hit.entity()));
var run = fx.play(caster, sequence(charge, bolt));
```

A location is copied. An entity anchor follows its owner until removal. Each projectile moves independently after launch. The hit callback runs on the hit entity's executor. Supply your own `skill` logic. When a sweep cannot be completed, only the affected particle waits. The default timeout is three simulation steps. A known failure dissipates immediately. Use `collisionFallback(2, CollisionFallback.VISUAL_ONLY)` to continue with no hit detection after a failure.

位置会被复制，实体锚点持续跟随，发射后的粒子独立移动。命中函数在被击中实体的上下文执行，伤害由插件决定。检测结果尚未返回时默认最多等待三个模拟步，确认失败后消散。选择纯视觉降级后，该粒子后续不再触发命中。

## Edit and reuse · 调整与复用

```java
var original = blackHole();
var quiet = original.edit(DISK.then(OUTER_EMITTER), e -> e.ratePerTick(1));
var left = fx.play(leftCenter, quiet);
var right = fx.play(rightCenter, original);
left.replace(DISK, spiral(SNOWFLAKE));
left.edit(tree -> tree.insertBefore(COLLAPSE, shockwave()));
left.speed(0.5);
left.seekTicks(10);
```

Use `parts()` to discover child paths. Direct groups use `part0`, `part1` and so on. Use `add(new Part("name"), effect)` for your own names. Inspect `state()`, `failure()` and `unresolved()` when diagnosing a play. `pause()`, `resume()` and `stop()` apply only to that handle. A stopped effect cannot retract particles already sent to a client.

默认按同一次播放的逻辑事件去重。跳转不会撤销已造成的伤害或还原历史地形。使用 `seekTicks(10, ReplayPolicy.PREVIEW)` 暂停玩法事件，或使用 `RETRIGGER` 允许重播事件。下一次普通跳转恢复去重。用 `parts()` 可以查看可编辑的子节点。修改一份实例不会影响另一份。停止后已发出的粒子自然消散。

## Motion and limits · 运动与开销

```java
var path = bezier(vec(-2, 0, 0), vec(0, 4, 0), vec(2, 0, 0));
var snow = emitter(SNOWFLAKE).along(path).easing(ZeroParticle::smooth)
    .durationTicks(60).lifetimeTicks(40).ratePerTick(3)
    .acceleration(p -> vec(-0.02 * p.z(), 0.01, 0.02 * p.x()));
var varied = snow
    .update(p -> p.lifetime(p.index() % 2 == 0 ? 20 : 40))
    .appearance((p, style) -> p.age() < 5 ? point(END_ROD) : style);
fx.play(center, varied);
```

Distances use blocks, time uses ticks, angles use radians. Position, velocity, acceleration and trail data are server-side. Curve and force callbacks should be pure. `preview(tick, output)` samples mathematical animation locally without dispatching events, accessing the world or reproducing historical collisions. Use `frame(...)` for a custom painter. An unbounded `repeat` needs an explicit stop or duration.

默认每次播放最多同时维护 8,192 个逻辑粒子、每刻绘制 4,096 颗粒子并记录 65,536 个去重事件。使用 `ZeroParticle.extension(liveParticles, drawsPerTick, eventHistory)` 调整。超过渲染预算的绘制会被跳过，逻辑运动和命中仍继续。模拟或事件历史超限会报告失败。回退时最多重建 4,096 刻历史，实时世界的模拟按当前环境重新开始。上线前请结合观众数和实际网络开销压测。
