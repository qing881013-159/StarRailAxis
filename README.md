# StarRailAxis 设备端自动化

StarRailAxis 是基于 MaaFwApp / MaaFramework 的 Android 点击自动化应用，用于在手机本地通过虚拟屏运行「崩坏：星穹铁道」，用模板识别和点击编排任务。原排轴、伤害计算、机制模拟、Wiki 数据和相关 UI 已从工作区删除；旧计算归档、旧计算 APK、账号解析数据与 hsdsdb 伤害研究目录均已清理。

## 主要功能

### 自动任务

- 内置星铁 Project Interface：
  - 启动星铁（官服）
  - 启动星铁（云·官服）
  - 启动星铁（B服）
  - 启动星铁（国际服）
- “我的任务”：列出在编辑页保存的用户任务，可直接运行。
- 运行前通过 Shizuku 或 root 在虚拟屏上启动目标应用。

### 任务编辑

“编辑”标签提供：

- 启动虚拟屏并实时预览
- 在预览上触摸操作游戏
- 截图当前虚拟屏
- 拖拽框选区域
- 保存为模板图片
- 添加“识别模板并点击”步骤
- 添加“等待”步骤
- 删除步骤
- 保存任务
- 运行任务

步骤会转换成 MaaFramework pipeline：`StartApp`、`TemplateMatch`、`Click`、`DirectHit` 和 `post_delay`。

## 运行要求

- Android 9（API 28）及以上
- Shizuku 或 root
- 目标游戏已安装
- 首次运行授予通知、电池白名单等权限

## 工程结构

- `app/`：MaaFwApp 外壳、任务编辑页、用户任务执行
- `hidden-api/`：Android 隐藏 API 桥接
- `pi/`：星铁 Project Interface 与启动 pipeline
- `pi-profile.yaml`：MaaFwApp 的资源打包配方
- `LICENSE`：AGPL-3.0
- 用户任务数据保存在应用外部私有目录的 `user_task/` 下，模板在 `user_task/templates/`

## 构建

当前设备环境需要：

- JDK 17
- Android SDK 37 平台与 build-tools
- MaaFramework Android 产物（`scripts/setup_maa_framework.py`）
- arm64 预编译 native：`libbridge.so`、`liblauncher.so`、`libagentexec.so` 和 `libc++_shared.so`
- 本 arm64 主机上 x86_64 的 AAPT2/AIDL 通过 QEMU shim 运行

构建命令示例：

```bash
gradle :app:assembleDebug \
  -Pandroid.aapt2FromMavenOverride=/root/toolchains/aapt2-shim37/aapt2
```

`local.properties` 中需要配置 `sdk.dir`、`pi.profile` 和 `build.debugAbi=arm64-v8a`。

## 当前验证

- `:app:verifyPiAssets` 通过，内置 4 个星铁启动任务。
- 编辑器相关单元测试通过：
  - `UserTaskPipelineTest`：2 个
  - `UserTaskStoreTest`：1 个
- 0.1.1 已在真机验证：
  - Shizuku 已授权，特权服务就绪；
  - 云星铁在虚拟屏中启动并显示实时预览；
  - 截图对话框可框选“开始游戏”并保存模板；
  - 任务出现“识别并点击 模板”步骤；
  - 运行任务后画面从云星铁启动页变成星铁加载画面。
- 0.1.2 增加了 `PiInstaller.ensureInstalled()`。
- 0.1.3 增加了用户任务自动收尾清理和“星铁启动（4个任务）”预设配置。
- 0.1.3 已覆盖安装；更新后 Shizuku 授权被清除，当前需要在 Shizuku 里重新授权 StarRailAxis。

## 已知限制

- 0.1.3 已安装，但 Shizuku 重新授权、任务收尾清理和预设刚刚配置尚未复测。
- “自动任务”页内置启动任务需要先在“选择配置”里创建运行配置；0.1.3 已提供预设模板。
- 应用图标仍为 MaaFwApp 默认图标。
- 版本名仍沿用 MaaFwApp 的 git 版本。
