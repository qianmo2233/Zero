# ADR-0032: 单次粒子绘制与可选的 Zero Particle 引擎

> English summary: Core draws static shapes. Explicitly registered Zero Particle starts on the first animated play, reuses Core descriptions and owns simulation and editing per plugin.

- 状态：accepted
- 日期：2027-01-02
- 决策者：API owner / runtime owner
- 关联：`docs/zero-design.md` §3.7、ADR-0014、ADR-0025、ADR-0029、ARCH-Z02、ARCH-Z07、ARCH-Z09、ARCH-Z14

## 背景

一次性绘制圆环只需要粒子样式和采样点。跟随、碰撞、跳转和编辑需要跨刻状态。让普通插件为动画承担常驻任务或扩展体积会增加接入成本。

## 决策

1. 新增 particle 切片。Core 提供不可变图形、发射服务与每次播放的句柄。可选的 `dev.akinova:zero-particle` 仅编译依赖 API、kernel 和 provided Paper。扩展可读取基础图形，将其编入动画，Core 不依赖扩展类。
2. 插件用 ZeroBuilder 显式注册工厂。每个 Zero 实例首次播放高级效果时在全局上下文创建一次引擎。关闭时先停止播放再关闭执行器。禁止全局注册表和服务扫描。
3. 效果定义与播放状态分离。跨区域检测分段处理并限制等待时间。无法确认时默认消散，禁止误报命中。回退默认按每次播放的逻辑事件去重。纯预览和再次触发需要显式选择。
4. 公开 API 增加 14 个顶层类型和 6 个嵌套类型，预算从 118/43 调整至 132/49。扩展使用独立的顶层类型。允许 Core 直接接收 Paper 的 Particle 和 Color，其余平台类型限制保留。新模块必须通过归档隔离、重定位、文档和覆盖率检查。

## 后果

引入高级效果时需同时打包同版本的两个构件。引擎保存服务端模拟状态，无法撤回已发出的原生粒子，也无法回滚世界。第一次高级播放需要一次全局调度，关闭和初始化失败会结束相应的等待请求。

## 替代方案

全量打包会增加仅用静态图形时的体积。完全独立的绘制服务会让 Core 图形难以复用。隐式扫描扩展与重定位和插件隔离要求冲突。

## 复核日期

2027-07-02
