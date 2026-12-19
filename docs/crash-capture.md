# 原生崩溃采集

`hook/native-core/src/crash_core.cpp` 实现 XPCR v1 崩溃记录，由 `NativeCalls.crash_init` 在模块加载后启用。

## 采集流程

1. 安装 `SIGSEGV`、`SIGBUS`、`SIGILL`、`SIGFPE`、`SIGABRT`、`SIGTRAP` 处理器并准备备用信号栈。
2. 崩溃时重新读取 `/proc/self/maps`，生成本次崩溃专用的可读区间和执行映射快照。
3. 在 arm64 和 x86_64 上使用 NDK 自带的 LLVM libunwind，从信号上下文恢复 PC、SP、FP、LR 后执行 CFI 栈展开。
4. CFI 结果不足 3 帧或初始化失败时，使用已校验可读性的帧指针链作为后备。
5. 写入 XPCR v1 固定容量记录：信号、线程信息、帧、执行映射、模块、crumbs、CRC32 校验尾。
6. 将原始 `siginfo` 与 `ucontext` 交给前序信号处理器，按 `SA_SIGINFO` 选择正确的调用 ABI，并遵循其信号屏蔽、`SA_NODEFER` 与 `SA_RESETHAND` 语义。

## 数据结构

- 记录头固定 144 字节，魔数 `XPCR`，版本 1，小端序。
- 最多 64 帧、128 个执行映射、16 个模块、64 条 crumbs，最大记录 10664 字节。
- `module_id` 通过 `crash_registerModule` 登记的 `[start, end)` 地址范围匹配，不再依赖映射路径中的包名文本。
- crumb 使用计数票据与单槽序号发布，读取端只接受序号完整且稳定的记录。
- `FLAG_CRUMB_OVERFLOW`、`FLAG_FRAME_OVERFLOW`、`FLAG_MAP_OVERFLOW` 标记容量截断。

## 信号转发

记录完成后关闭记录文件。对默认、忽略或缺失的前序处理方式，恢复 `SIG_DFL` 并重发信号，确保进程按原信号终止。对自定义处理器，按它注册时的简单处理器或 `SA_SIGINFO` 三参数 ABI 直接调用，传入原始 `siginfo` 与 `ucontext`；调用期间应用其 `sa_mask`、`SA_NODEFER` 与 `SA_RESETHAND` 语义，返回后恢复原屏蔽字。自定义处理器返回后控制权交回原故障现场，与系统链式处理行为一致。

## 测试入口

构建时设置 CMake 选项 `CRASH_TEST_ENTRY=ON` 会导出 `NativeCalls.crash_test(mode)`，用于在设备上触发五类故障并检查记录解析、回溯帧与信号退出状态。该入口默认关闭，不进入发布构建。

## 已知边界

- 备用信号栈在初始化线程上设置，其他线程发生普通故障时使用其当前线程栈；其他线程栈溢出导致无法投递处理器的情况不在覆盖范围内。
- libunwind 只对可解析 `.eh_frame` 的本地镜像提供 CFI 展开；JIT 生成代码或无展开信息的汇编由帧指针后备处理。
- `crash_core` 自身在处理器路径不分配内存；NDK libunwind 的锁与缓存行为由工具链实现决定，取得多少调用帧仍受栈可读性和 64 帧上限约束。
