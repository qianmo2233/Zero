---
title: "资源作用域"
description: "把监听器、任务、命令、子作用域和清理动作放进同一条生命周期。"
---

一场比赛或一次玩家会话通常会同时登记多项资源：一个事件监听器、一个重复任务、一条命令、
一组状态，以及一个需要关闭的值。`ZeroScope` 让这些资源只有一个所有者。关闭作用域时按确定
顺序全部撤销，因此某条退出路径漏写清理也不会留下回调或命令。

## 1. 拥有一组登记项

通过 `zero.scope()` 打开顶层作用域，在整组生命周期结束时关闭它。创建和关闭都应在服务器
全局线程执行。

```java
public final class Match {
    private final ZeroScope scope;
    private final Signal<Integer> score;

    public Match(Zero zero, UUID matchId) {
        this.scope = zero.scope("match-" + matchId);
        this.score = scope.signals().state(0);
        scope.listen(PlayerQuitEvent.class, event -> {
            if (participants.contains(event.getPlayer().getUniqueId())) {
                finish();
            }
        });
        scope.scheduler().runRepeating(Ticks.of(20), Ticks.of(20), task -> {
            if (expired()) {
                finish();
            }
        });
    }

    public void finish() {
        scope.close();
    }
}
```

`scope.close()` 会移除监听器、取消重复任务、释放该作用域的信号图，并关闭作用域拥有的其他
资源。重复调用或从两条退出路径调用时，只有第一次生效。`Zero.close()` 会关闭仍未关闭的顶层
作用域。

## 2. 嵌套更短的生命周期

当会话中的一部分比其余部分更早结束时，创建子作用域：

```java
ZeroScope game = zero.scope("game");
ZeroScope round = game.child("round");
round.listen(PlayerJoinEvent.class, event -> { /* ... */ });

round.close(); // 只结束这一回合，game 和其他子作用域继续运行
```

关闭父作用域会先关闭全部子作用域。子作用域可能使用父作用域的资源，因此子作用域总是先于父
作用域的监听器、命令和任务关闭。名称只是诊断标签，不要求唯一；失败路径形如 `game/round`。

## 3. 登记作用域拥有的资源

| 资源 | 调用 | 说明 |
| --- | --- | --- |
| 监听器 | `listen(Event.class, event -> ...)` | 默认优先级的监听器，保持注册直到关闭。处理器异常会记录日志，监听器保持注册。 |
| 带策略的监听器 | `listen(Event.class, priority, ignoreCancelled, handler)` | 显式指定服务器优先级和已取消事件策略。 |
| 任务 | `scheduler().runLater(...)`、`runRepeating(...)`、`runAsync(...)` | 通过该视图创建的任务都在关闭时取消，尚未开始的排队回调会被拦截。 |
| 命令 | `command(commandInstance)` | 把已构造的 `@Command` 实例绑定到作用域。 |
| 可关闭值 | `own(resource)` 或 `own(resource, release)` | 在作用域关闭或提前关闭返回的登记句柄时释放。 |
| 清理动作 | `onClose(() -> ...)` | 按登记的逆序执行。 |
| 信号 | `signals()` | 返回归该作用域所有的 `SignalScope`，关闭顺序已经处理好。 |

每个调用都会返回一个句柄或任务句柄，可以提前释放单个资源。监听器和通用资源的登记句柄可在
任意线程关闭；命令登记必须在全局线程关闭。释放后的句柄会脱离作用域，作用域关闭时不会再次
释放。

## 4. 命令使用注解实例

作用域不会增加第二套命令语法。按正常方式编写 `@Command`/`@Subcommand` 类，然后传入实例：

```java
ZeroScope session = zero.scope("session");
session.command(new SessionCommand(dependency));
```

该实例与激活期命令使用相同的参数、权限、冷却、帮助和消息编译流程。运行期命令类如果位于默认扫描包内，必须标注 `@Command(runtimeOnly = true)`：激活扫描会跳过它，因此只能通过 `scope.command(...)` 登记；用 `ZeroBuilder.command(...)` 声明它会得到明确诊断并被拒绝。作用域拥有的是安装关系，
不是对象本身：请先构造好依赖，这里不会执行容器成员注入或 `@PostConstruct`。撤销或关闭一条
命令不会影响其他根命令。服务器会为在线玩家刷新命令树；在 Folia 上刷新可能是尽力而为，如果
平台报告无法更新，客户端可能需要重新连接。

## 5. 清理失败与关闭顺序

清理失败不会阻止其余资源关闭：

```java
List<ZeroScope.Failure> failures = scope.closeWithFailures();
```

每个失败包含作用域路径、动作和原因。`scope.close()` 会把每个失败按 `ZERO-5007` 记录为警告；
`closeWithFailures()` 返回列表而不自行记录。单独关闭某个登记句柄时，失败会在该调用处抛出，
此时句柄已经脱离。关闭不会等待已经开始的事件处理器、命令或异步回调，也不会中断它们；这些
回调需要能接受作用域在运行结束时已经关闭。重复关闭是空操作；关闭后再使用作用域会报
`ZERO-5002`。

## 6. 线程与 Folia

创建作用域、创建子作用域、调用 `signals()`、`listen`、`command`、`own`、`onClose` 和关闭
作用域都要求服务器全局线程，违反会报 `ZERO-5001`。`isClosed()` 可在任意线程读取。

调度器视图沿用 `Scheduler` 的规则：在当前线程调用，由方法决定在全局还是异步上下文执行。
动作在请求的上下文里运行。区域和实体工作仍应使用 `zero.executors()`；作用域调度器不会
假装这些上下文位于同一个线程。

在 Folia 上，区域事件或区域命令不在全局线程中运行，需要显式移交关闭：

```java
zero.executors().global().execute(scope::close);
```

在全局任务执行之前作用域仍然有效，因此期间不要从其他线程继续登记资源。

## 7. 选择正确的生命周期

- 监听器、任务或状态贯穿整个插件：使用组件或根 `SignalScope`。
- 只等待下一次匹配事件：使用 `zero.listener(Event.class)`，而不是作用域监听器。
- 一组资源一起结束：使用 `ZeroScope`，更短的部分可以用子作用域。
- 区域或实体上的工作：使用 `zero.executors()`；需要随作用域一起取消时，可用 `own(...)`
  接管执行返回的句柄。

[API 参考](../../api-reference/runtime.mdx) · [命令](./commands.md) ·
[调度与监听器](./scheduling.md) · [信号](./signals.md)
