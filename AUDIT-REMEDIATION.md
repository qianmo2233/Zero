# Zero 0.10.0 审计整改报告

> 对应审计：`audit/AUDIT-REPORT.md`（2026-12-16，93 项去重发现：12 P1 / 48 P2 / 33 P3）
> 整改版本：`0.10.0` · 完成日期：2026-12-16
> 本轮整改保留了 `audit/` 下的原始审计证据与场景工程，未修改审计结论；生产代码、测试、构建、脚本、CI 与文档均在审计结论基础上整改。

## 1. 结论

- **P1 12/12 全部修复并验证**，含真实 Paper/Folia 服务器验证。
- **P2/P3 发现全部给出落地修复或明确处置**：行为修复、门禁加强、文档/发布事实修正、过度设计收敛；少量保留项与人工验证项在「已知限制」中明确记录，未以“文档化”替代本可修复的缺陷。
- 主门禁 `./mvnw -B -ntp clean verify -P relocation` **BUILD SUCCESS**：**714 个测试（713 通过、1 个既有 skip；0 failure/0 error）**，其中包含 `RelocationIT` 深测、`PublishArtifactIT`、`StructureReportIT`、合并覆盖率门禁、迁移/发布门禁。
- 合并行覆盖率 **83.59%（7394/8846）**，较审计基线 74.66% 提升 8.93 个百分点；模块归因已修正：kernel 88.59%、api 89.82%、data 74.42%、bukkit 81.63%、bootstrap 81.75%（原 4.9% 归因错误）、paper-platform 68.71%。
- 发布物 `zero-paper-0.10.0.jar`：532 KB、376 项、310 个类，无第三方类、无服务/元数据泄漏。
- 文档站 `pnpm build`（含 `check-export`）**PASS**：208 HTML 页面、11,005 链接、中英双语、121 个 API 类型目录项（含嵌套类型）。
- 真实服务器验证：
  - **Paper 26.3 build 258**：消费者插件 ArenaPass `AUDIT-E2E OK stages=9`（`data=ok … flush=ok`），干净 disable；`scripts/paper-smoke.sh` **PASS**（自包含 bundle、`ZERO-SMOKE OK`、clean stop）。
  - **Folia 26.3 build 31**：probe 启用/关停干净、**无 `ZERO-5001`**；items 78/78、scope 20/20、data 写入→重启→读取、运行期命令（外部 console dispatch）通过；`scripts/folia-smoke.sh` **PASS**（`ZERO-SMOKE OK`、clean stop）。
  - 真实玩家/客户端交互（真实 GUI 拖拽、对话框 ESC/数字精度、Folia 玩家区域交互）仍属人工验收项，已在 `docs/releases/0.10.0.md` 的 Known limitations 记录。

## 2. P1 验收矩阵

| 发现 | 修复 | 回归/真机证据 |
| --- | --- | --- |
| **AUD-LEAD-01** Folia 关服 `ZERO-5001` 跳过全部清理 | `FoliaRuntimeBackend` 接受 global tick、`server.isStopping()` 的 shutdown 线程，以及构造时捕获的 Folia server activation thread；`ZeroPlugin.onDisable` 在 `RegionShutdownThread` 完整清理 | `FoliaRuntimeRegressionTest`（6）；真实 Folia probe/smoke 无 `ZERO-5001`、clean stop；`FoliaRuntimeBackendTest` |
| **AUD-LEAD-02 / GOV-01** smoke 脚本不可用 | 重写 `scripts/smoke-common.sh`、`smoke-bundle.sh`、`paper-smoke.sh`、`folia-smoke.sh`：自包含 bundle、等待 `Done (`、等 `ZERO-SMOKE OK` 再 stop、分阶段超时、负向检查、`--bundle-only` 无 secret 自检；demo `plugin.yml` 加 `folia-supported: true`；CI 缺 secret 显式 SKIPPED | Paper/Folia 真机 smoke 均 PASS；`CiWorkflowPolicyTest` |
| **AUD-LEAD-08 / E2E-02** 主线程 `flush()`/`commit()` 死锁 `ZERO-3104` | `JsonDataStore.flush()` 在调用线程 claim 已排队/当前 dirty 并同步 drain；`writeLock` 保序；普通 save 仍异步合并写；失败恢复链修复 | `DataStoreTest#flushDrainsQueuedWritesWhenTheSchedulerNeverRuns`、`DataRegressionTest` 主线程 flush/commit；真实 Paper ArenaPass `data=ok … flush=ok` |
| **AUD-CONF-01/02/05** YAML 写回破坏块序列/扁平键/标量引用 | 新增 `YamlDocument`（SnakeYAML `compose` 精确定位 mark），`YamlConfigWriter` 只替换目标区间；字符串/converter 输出统一双引号、按需引号键、保留注释/未知键/块样式；BOM 剥离、CRLF 保留 | `ConfigRegressionTest` 19 项；consumer 视角 audit `Config*ScenarioTest` 17/17 |
| **AUD-DATA-01** 64 位整数精度丢失 | JSON 解析整数为 Long/BigInteger，`ValueCodec` 精确整型转换（拒绝小数/越界） | `DataRegressionTest#longColumnsAndIdentifiersAbove2Pow53SurviveRestart`；audit DATA 场景通过 |
| **AUD-DATA-06 / E2E-04** 关闭时持久化未提交事务 | `close()` 先回滚 activeTransaction（WARNING）再同步 flush | `DataRegressionTest#closingTheStoreWithAnUnfinishedTransactionRollsItBack` |
| **AUD-ASYNC-01** 信号 effect 上限按执行次数计数 | 按轮派发（每轮处理轮开始时的全部 pending，按创建序），轮数上限 100；>100 effect 一次写入不丢弃 | `SignalRobustnessTest#oneWriteCanDispatchMoreThanHundredEffectsInOneRound` |
| **AUD-ASYNC-02** Folia delay=0 重复任务抛 IAE | `FoliaRuntimeRules.repeatingInitialDelay` 将 <=0 归一化为 1 tick；async 保持 0，one-shot 仍 `run`/`runDelayed` | `FoliaRuntimeRegressionTest`；真实 Folia smoke（demo 含 `@Scheduled` 心跳）通过 |
| **AUD-UI-01** 菜单打开时 `InventoryDragEvent` 未取消 | `BukkitUiBackend` 以 LOWEST 监听取消 Zero 菜单 view 上的拖拽（含玩家背包槽），菜单外不拦截 | `BukkitUiBackendTest` 拖拽用例；`UiMenuScenarioTest` 拖拽用例转绿 |
| **AUD-E2E-01** 运行期专用 `@Command` 与默认扫描冲突 | `@Command(runtimeOnly = true)`（`@since 0.10.0`）：扫描跳过、只能经 `ZeroScope.command(instance)` 安装；`ZeroBuilder.command` 明确拒绝并提示 | `RuntimeAuditRegressionTest#aRuntimeOnlyCommandInTheScannedPackageIsSkippedAndInstalledByAScope`；文档同步 |

## 3. 分领域整改摘要

### 3.1 运行时 / 生命周期 / Scope / 信号 / 执行 / 选择
- RT-01..RT-12 全部处理：scope 内关闭延迟释放、关闭清理可写自身 state/释放兄弟、失败 rollback 保留 suppressed、`@Scheduled` 签名校验、激活 `enable()` 线程守卫、注解 FQCN 精确匹配、override 单次执行、`reload()` 守卫、`@Name` 类型诊断、命令实例纳入 `@PlayerCache` 扫描、关闭中 off-thread 拒绝、`Platform` 拥有 execution/selection 生命周期（runtime 对 `AutoCloseable` execution 兜底）。
- ASYNC-03..ASYNC-12 全部处理：失败 effect 保留依赖并可恢复；dispose/首跑失败即移除；关闭取消排队 Execution 并完成 future（`CancellationException`）；任务句柄取消/回收与 close 竞态线性化；Folia/Bukkit `ScheduledTask` 垫片容错；Folia 目标 owning region 线程允许 handle 访问；创建序派发；`Ticks` 拒绝 NaN/Infinity/溢出；关闭清理语义；Selection closed 状态与快照可读。
- 简化：`ScopeScheduler` 去重、`TrackedTask` 统一、`ScopeRuntime.CommandBinder` 移除、清理失败统一 `ZERO-5007`；保留 `AsyncSignal`/`AsyncValue` 兼容 API（ADR-0026）。
- `@PlayerCache` 在 Folia quit 线程的 purge 整体经 `scheduler.sync` 交回 global 线程；仅当 scheduler 已关闭（关服）时回退事件线程并依赖 shutdown-safe 检查。

### 3.2 命令 / 配置 / 数据
- 命令：重复 `@Arg` 编译期 `ZERO-1103`；任意 parser 异常（含 Duration 溢出）收口为 `ZERO-1103`；非有限数值拒绝；enum 按 `name()` 补全；贪心参数后续 token 仍补全；material 补全使用实例缓存；激活 install/uninstall 刷新在线命令树；`install` 失败可重试；关闭后 `register` 拒绝 `ZERO-1201`；控制台 player-only 路由回执已测试验证。
- 配置：结构化写回（块序列、块标量、引号键、4 空格、扁平点号键、流式列表、注释、未知键）；数值严格转换；converter 按声明类型解析/写出；`ConfigModel.save()` 失败回滚最近成功快照；标量/子路径冲突 `ZERO-2101`；BOM/CRLF 处理。
- 数据：非有限值 save/writer 双重拒绝；深度 256 / 64 MiB 上限、深层脏文件 quarantine；`List<String>` 泛型校验；`key=true` 至多一行未设置；enum 按 name 排序；查询值严格校验；唯一冲突报实际列；事务只触碰被改表；quarantine 非原子 move 回退与表注册回滚。
- 已知边界：被整体替换的块序列/块标量内部注释会随值块替换消失；flow mapping 内插入新键明确拒绝。

### 3.3 物品 / 文本 / UI
- 物品：快照 `version:1` + 严格已知字段类型；非有限 CMD 拒绝；InvalidKey/StackOverflow/NPE 不泄漏；AIR/LEGACY 材质 builder 拒绝、`Items.read(AIR)` 为空；`glow()`/`glint()` 返回渲染生效覆盖（typed → controlled → raw，remove/reset 归零）；空/null setter 清 remove/reset；旧/现代 CMD 互斥 last-write-wins；`zero.items()` 两个 overload 统一插件 marker（`Items.render(spec)` 低层默认入口保留）；`ItemSpec` 597→525 行并拆出包内 helper。
- 文本：`Arg` 名收紧为 `[a-z0-9_-]+`，渲染对坏模板回退原文不抛异常；catalog 不可变快照 + 并发安全 reload；locale-aware `has`/`renderOrDefault`/`sendOrDefault`；`ZERO-5004` 走 `ErrorCode.MISSING_CATALOG`；删除未用 `ZERO-5003`。
- UI：拖拽拦截、shutdown 关闭背包并触发 `onClose`、关闭后拒绝交互 `ZERO-5002`、尺寸变化 update 触发旧 `onClose`、`fillBorder` 优先于 `fill`、按钮注册序、Form 有限数与精度、Confirm/Form 禁止 ESC、取消 `InventoryOpenEvent` 不留会话、MockBukkit 对话框缺失以 `ZERO-5008` 清晰诊断。
- E2E-06 采用「包内可测纯转换 seam + `ZERO-5008` 诊断」；未新增公共 presenter 注入 API（内置 builder 无 hook，自定义 `Platform`/`UiBackend` 可注入）。

### 3.4 治理 / 门禁 / CI / 脚本 / 基准
- SourceRules 升级为 **javac AST 扫描**（18 条规则，覆盖审计列出的全部绕过形态 + 新 `UNASSIGNED_PACKAGE`/`PLATFORM_CLASS_LOOKUP`），30+ 违规 fixture + clean fixture。
- `PlatformTypes` 单一 allowlist 来源，覆盖 public field、方法/构造器参数返回、泛型实参、数组/可变参、父类/接口、类型界；12 种泄漏 fixture 自测，`allowlistIsClosed` 有效。
- `ApiIndex` schemaVersion 2：**95 顶层 + 26 嵌套 = 121**，预算 **100/40**；嵌套类型要求 Javadoc+`@since`≤项目版本；拒绝 unassigned 包；网站 API catalog 同步生成并校验 121 行。
- `RepositoryPolicyTest` 自动枚举 ADR（26 篇全过，含新增 ADR-0025/0026）；严格 debt 表、ErrorCode↔catalog↔测试↔枚举引用/禁裸字面量门禁。
- 覆盖率门禁合并 6 模块执行数据（`report-aggregate`）：aggregate≥70% + 模块下限（75/75/55/65/30/50）；实际 83.59%，bootstrap 归因修正为 81.75%。
- `ArchitectureTest` 去掉 `allowEmptyShould`，增加非空/层切片归属断言与逐规则 fixture 自测；`DependencyPolicyTest` 检查 profiles/dependencyManagement/版本属性/示例与基准版本；`DocumentationConsistencyTest` 交叉校验 POM 工具链、CHANGELOG、API 计数/预算、quickstart/examples、ADR 索引。
- `StartupScanBudgetTest`：合成 100 组件 + 20 命令，warm 后约 1 ms，CI 阈值 1500 ms（目标 100 ms）；JMH smoke 纳入 CI；`zero-benchmarks` 定位说明修正。
- 安全/供应链：release 要求 signed annotated tag、缺 Central/GPG 硬失败、发布后等 Central 可见再建 GitHub release、清理 GPG/settings；CI 新增 SBOM（CycloneDX）与 OSV 扫描（4 个 advisory 均 provided/build，0 blocking）、Dependabot；`RelocationIT` 加深并纳入 CI/release；`PublishArtifactIT` 加强。
- 真实 smoke 脚本 + CI 显式跳过（`::warning` + job summary），不再静默成功；`zero-demo` 声明 Folia 支持。

### 3.5 文档 / 网站 / 发布事实
- 升级并统一到 **0.10.0**：新增 `docs/releases/0.10.0.md`、CHANGELOG 0.10.0、`docs/releases/0.10.0.md`、COMPATIBILITY/PROJECT/rules/error-codes/debt 基线、quickstart/examples/网站。
- 修正 0.9.0 历史事实：94/100（非 95）、8 leaf modules/1 artifact、`ZeroIntegrationTest` 位置、模块名前缀注记、UltiTools gap audit 状态。
- 新增 ADR-0025（嵌套 API 预算）与 ADR-0026（审计整改与过度设计处置）；ADR-0024 补 `zero-design.md` 链接；ADR 自动枚举通过。
- 全量行为文档同步（EN+ZH）：Folia 线程/关服、主线程 flush/事务、YAML 写回矩阵、命令/配置/数据边界、快照 v1/CMD/glow/marker、Arg/locale、UI 生命周期/ESC/精度/`ZERO-5008`、错误码目录、门禁/覆盖率/索引刷新/benchmark/smoke/SBOM。
- 已知人工验收项与兼容性变化写入 release notes；`ZERO-5003` 移除、`ZERO-5008` 新增登记。

## 4. 验证命令与结果

```bash
# 1. 主门禁（CI/release 同款；含 Spotless、全部单测/IT、合并覆盖率、Javadoc、relocation）
./mvnw -B -ntp clean verify -P relocation
# => BUILD SUCCESS；714 tests（713 passed, 1 skipped），0 failures/errors；覆盖率 83.59%

# 2. 真实服务器 smoke（使用 /tmp/zero-servers 下的 Paper 258 / Folia 31）
PAPER_JAR=/tmp/zero-servers/paper-26.3-258.jar ./scripts/paper-smoke.sh
# => PASS：bundle 565,739 B，ZERO-SMOKE OK，clean stop
FOLIA_JAR=/tmp/zero-servers/folia-26.3-31.jar ./scripts/folia-smoke.sh
# => PASS：bundle loaded，ZERO-SMOKE OK，clean stop（无 ZERO-5001）

# 3. 真实 Paper ArenaPass（audit/e2e-plugin 重新构建并安装到测试服）
# => AUDIT-E2E OK stages=9 shopItems=6 season=S1 ... data=ok ... flush=ok
# => onZeroDisabled 正常，无 enable/disable 错误

# 4. 真实 Folia probe（audit/probe-plugin）
# => enable/disable 干净、无 ZERO-5001；items 78/78；scope 20/20；
#    data-write 后重启 data-read 持久化；commands-open → 外部 audit-scoped ping → commands-close 通过

# 5. 文档站
cd website && CI=true pnpm install --frozen-lockfile && pnpm build
# => PASS：208 HTML、11,005 links、121 catalog rows（含嵌套类型）
```

### 审计场景复跑说明

`audit/scenarios` 以 `dev.akinova:zero-paper:0.10.0` 复跑 175 个测试：**基线 89 失败 → 27 失败**。27 项均为旧 characterization/旧缺陷断言或场景自身断言问题，**无产品回归**，分为：

1. **行为按审计要求变化后旧断言翻转（24 项）**：AUD-ASYNC-08 Folia handle 拒绝→允许；AUD-ASYNC-12 selection 关闭后拒绝；`Ticks.ofSeconds(1e300)` 现在早拒绝；DATA NaN 现在 save 拒绝；DATA 深层 JSON 现在 quarantine 成功；E2E-02/E2E-03/E2E-04/E2E-05/E2E-06/E2E-08 旧缺陷断言（6）；ITEM CMD 互斥（2）、AIR 由 NPE→IAE、非有限 CMD 早拒绝、marker 统一、round-trip 不再保留双 CMD（共 6）；RT-01 完整关闭后 `isRunning=false`；TEXT 旧 catalog-wide `has`；Arg 非法名构造期拒绝（2）；UI shutdown 后拒绝新交互（2）；UI shutdown 关闭背包导致旧断言 NPE。
2. **场景自身断言问题（3 项）**：SignalGraph `audAsync03` 两个用例对失败后重跑次数预期算术错误（失败期间 `runs` 不递增 / 额外一次 right 写入）；`UiMenuScenarioTest` 把 3×9 菜单的 slot 10 当作左边界（左边界应为 slot 9，实现正确返回 border）。

对应行为均有仓库内回归测试（`SignalRobustnessTest`、`RuntimeAuditRegressionTest`、`DataRegressionTest`、`ConfigRegressionTest`、`CommandRegressionTest`、`ItemSnapshotValidationTest`、`BukkitUiBackendTest`、`PaperDialogsTest`、`FoliaRuntimeRegressionTest` 等）与真机验证覆盖；未为迁就旧场景而保留缺陷。

## 5. 已知限制与有意保留

- **真实客户端/玩家交互**：真实 GUI 拖拽、对话框 ESC/数字输入精度、Folia 玩家区域交互、多玩家会话仍属人工清单；MockBukkit/fake-Folia 与真实服务器控制台/插件探针已覆盖其余路径。
- **对话框注入口**：内置 builder 无公共 `DialogPresenter` 注入；MockBukkit 下抛 `ZERO-5008`；自定义 `Platform`/`UiBackend` 可注入 fake backend。`PaperDialogDefinition` 提供包内可测 seam。
- **结构保留**：两份 JSON codec 因切片隔离保留并同步加固（ADR-0026）；`AsyncSignal`/`AsyncValue` 保留兼容并在 1.0 前评估；runtime 多所有权模型为有意 API 面（ADR-0026）。
- **配置写回边界**：被整体替换的块序列/块标量内部注释随值块替换消失；flow mapping 内插入键被拒绝；裸 YAML 显式 null 与缺失键仍按内核语义处理。
- **数据**：`Long` 主键自增仍按“当前最大 + 1”，删除最高行后 ID 可复用（既有文档语义）；`SingleSelection` 每次终结操作重新求值（捕获快照可获得稳定结果）。
- **自定义 platform**：非 `AutoCloseable` 的 `ExecutionService` 仍须由平台在 `Platform#close()` 中关闭；内置平台与 `AutoCloseable` 实现有 runtime 兜底。
- **发布流程**：release 现要求 signed annotated tag 与 Central/GPG 凭据，缺凭据硬失败；需先建立签名 tag 习惯。
- **OSV advisory**：4 个非阻断 advisory（guava/plexus-utils/commons-lang3/log4j-api，均来自 paper-api provided 或构建插件，不在发布物运行时依赖中）。
- **`audit/`**：保持原始证据与审计场景未改；上述 27 项旧场景未改写成新断言，仓库内回归测试为准。

## 6. 关键改动位置

- 运行时/Scope/信号/选择：`zero-api/.../runtime/**`、`zero-bootstrap/**`、`zero-kernel/.../runtime/**`、`zero-bukkit/.../runtime/**`、`zero-paper-platform/**`
- 命令/配置/数据：`zero-bukkit/.../{command,config}/**`、`zero-data/**`、`zero-kernel/.../{command,config,data}/**`、`zero-api/.../{command,config}/**`
- 物品/文本/UI：`zero-api/.../{item,text,ui}/**`、`zero-kernel/.../text/**`、`zero-bukkit/.../{item,text,ui}/**`、`zero-paper-platform/.../paper/ui/**`
- 治理与 CI：`zero-qa/**`、`scripts/**`、`.github/**`、`examples/**`、`zero-benchmarks/**`、`compatibility/api-index.json`、各 `pom.xml`
- 文档：`docs/**`、`website/content/**`、`README*.md`、`COMPATIBILITY.md`、`PROJECT.md`、`CHANGELOG.md`、`CONTRIBUTING.md`

> 状态跟踪：`AUDIT-REMEDIATION.md` 由整改 lead 维护；`audit/` 为审计原始工作区，未提交/未并入构建。
