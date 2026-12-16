# StarRailAxis · 星穹自动化

基于 [MaaFramework](https://github.com/MaaXYZ/MaaFramework) 的《崩坏：星穹铁道》自动化项目，包含 **Android 设备端** 和 **Windows 桌面端**：

- **Android 端**：通过虚拟屏在手机上运行星铁 / 云·星铁，用模板识别和点击编排任务。
- **Windows 桌面端**：通过 MaaFramework 的 Win32 控制器抓取本机星铁 PC 客户端窗口，同样支持任务编辑、识别点击、等待与滑动录制。

> **非官方项目**：与米哈游 / HoYoverse 无关，非商业粉丝项目。
>
> **美术素材版权声明**：© 米哈游版权所有。【《崩坏：星穹铁道》素材的权利归米哈游所有，其他内容的相关权利、利益均归各自所有者享有】。应用图标、启动图及仓库中的游戏相关美术素材来自米哈游公开的美术海报与「帕姆展览馆」表情包，仅作非商业展示；这些素材不在本项目的 AGPL-3.0 许可范围内，也不代表米哈游对本项目的授权。如权利人提出要求，我们会移除相关素材。
>
> 自动化工具可能与游戏用户协议存在冲突，请自行评估并承担使用风险。

## 功能

| 功能 | Android 端 | Windows 桌面端 |
|---|---|---|
| 自动任务 | 内置 4 个星铁启动任务（官服 / 云·官服 / B 服 / 国际服） | 启动官服 / 国际服 / B 服程序，打开云·官服网页 |
| 我的任务 | 保存、运行、重命名、编辑用户任务 | 同样保留 |
| 任务编辑 | 虚拟屏预览、全屏预览、截图裁剪、模板识别点击、等待、点击/滑动录制、与/或/非/与非/或非逻辑门、可选视觉 AI 识图（每次发图需确认，限轮执行） | 游戏窗口实时预览、全屏预览、截图裁剪、模板识别点击、等待、滑动录制 |
| 目标选择 | 首页选择星铁 / 云·星铁；任务可分别指定目标 | 首页选择官服 / 国际服 / B 服 / 云·官服 |
| 运行方式 | Shizuku 或 root；虚拟屏在后台运行 | 直接控制桌面上的游戏窗口，支持后台截图与前台输入 |

两端都支持把步骤转换成 MaaFramework pipeline（`TemplateMatch`、`Click`、`Swipe`、`DirectHit`、`post_delay`；Android 端另支持 `And`/`Or` 条件识别与 `inverse` 反转）。Android 端的条件门、坐标点击录入和视觉 AI 识图与 AppAxis 共用实现；桌面端本轮未同步这些新功能。原排轴、伤害计算、机制模拟和 Wiki 调用的数据与界面已移除，只保留自动化相关功能。

## 工程结构

```text
.
├── app/                 Android 端应用（MaaFwApp 外壳、任务编辑、用户任务）
├── hidden-api/          Android 隐藏 API 桥接
├── pi/                  星铁 Project Interface 与启动 pipeline
├── pi-profile.yaml      资源打包配方
├── semi-icons/          Semi Design 图标资源模块
├── desktop/             Windows 桌面端（Python + PySide6 + maafw）
├── scripts/             构建辅助脚本
├── docs/                设计文档
├── LICENSE               AGPL-3.0
├── LICENSE-LGPL-3.0.md   MaaFramework 的 LGPL-3.0 文本
├── LICENSE-GPL-3.0.md    LGPL-3.0 引用的 GPL-3.0 文本
├── LICENSE-APACHE-2.0    scrcpy / Shizuku 等 Apache-2.0 文本
└── THIRD_PARTY_NOTICES.md 第三方代码与组件声明
```

## Android 端

### 运行要求

- Android 9（API 28）及以上
- Shizuku（内置 13.6.0 安装/升级入口）或 root
- 已安装目标游戏（星铁或云·星铁）
- 首次运行需授予通知、电池白名单等权限

### 构建

需要：

- JDK 17
- Android SDK 37 平台与 build-tools
- MaaFramework Android 产物（`python scripts/setup_maa_framework.py`）
- arm64 预编译 native：`libbridge.so`、`liblauncher.so`、`libagentexec.so` 和 `libc++_shared.so`
- 在 arm64 主机上，x86_64 的 AAPT2/AIDL 通过 QEMU shim 运行

构建命令示例：

```bash
gradle :app:assembleDebug \
  -Pandroid.aapt2FromMavenOverride=/path/to/aapt2
```

`local.properties` 需要配置 `sdk.dir`、`pi.profile` 和 `build.debugAbi=arm64-v8a`。更详细的资源接入规则见 [INTEGRATION.md](INTEGRATION.md)。

### 当前状态

- Android 版本 0.3.0：同步 AppAxis 0.3.0 的步骤逻辑门（与、或、非、与非、或非）、点击/滑动录制、AI 识图及受限执行；0.2.4 起仅用上下箭头排序；0.2.2 补齐 GitHub 更新源仓库配置；0.2.1 起截图裁剪改为图片编辑器式界面；0.2.0 起包含新图标、加载界面和服务器/目标游戏选择。
- 0.3.0 的 AI 识图需在编辑页自行配置可信的 HTTPS OpenAI 兼容视觉 API 与密钥；每轮截图发送前需确认，最多 8 步、单轮执行限时 20 秒，可取消，不会自动循环。API 密钥使用 AndroidKeyStore 加密。请遵守目标应用规则，勿发送敏感画面。
- 0.1.x 时期已在真机验证过虚拟屏启动、模板裁剪、识别点击和用户任务收尾。
- 编辑器相关单元测试通过：`UserTaskPipelineTest`、`UserTaskStoreTest`；全量单测中存在 MockK/ByteBuddy 环境初始化失败，与业务断言无关。

### 已知限制

- 不同 ROM 对虚拟屏、后台运行和 Shizuku 的行为可能不同，需要真机验证。
- 任务数据保存在应用外部私有目录的 `user_task/` 下，模板在 `user_task/templates/`。

## Windows 桌面端

桌面端源码在 [`desktop/`](desktop/README.md)，使用 Python + PySide6，抓屏/模板匹配/点击/滑动通过 `maafw` 6.0.0 的 Win32 控制器完成。

快速开始：

1. 安装 64 位 Python 3.10 或更高版本。
2. 把 `desktop/` 复制到 Windows（路径尽量不含中文）。
3. 双击 `desktop/start.bat`，首次运行会安装依赖。
4. 在设置里为官服 / 国际服 / B 服选择 `StarRail.exe`，回到首页启动游戏，再到任务编辑里截图裁剪、添加等待、录制滑动并运行。

桌面端的截图方式、鼠标方式、窗口匹配、已知限制和排查说明见 [desktop/README.md](desktop/README.md)。在 Linux 开发机上可以运行 `desktop/` 的自动化测试：

```bash
cd desktop
python -m venv .venv
.venv/bin/pip install -r requirements-dev.txt
QT_QPA_PLATFORM=offscreen .venv/bin/python -m pytest -q
```

## 数据兼容

桌面端的任务文件与 Android 版 `user_task/data.json` 字段兼容：

```text
user_task/
├── data.json        任务与模板登记
└── templates/       模板 PNG
```

Android 版的任务和模板可以复制到桌面端的 `%APPDATA%\StarRailAxis\user_task\` 中继续使用；云·星铁任务在桌面端不支持自动点击，需要改为桌面服务器。

## 许可证

本项目代码以 **AGPL-3.0** 发布，完整文本见 [LICENSE](LICENSE)。仓库中的游戏美术素材（图标、启动图等）版权归米哈游所有，不在 AGPL-3.0 授权范围内，详见上方素材声明与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。仓库内还包含或依赖其他开源项目，请同时遵守各自的许可证：

- MaaFwApp、MaaMeow：AGPL-3.0
- MaaFramework / maafw：LGPL-3.0（[LICENSE-LGPL-3.0.md](LICENSE-LGPL-3.0.md)、[LICENSE-GPL-3.0.md](LICENSE-GPL-3.0.md)）
- scrcpy、Shizuku：Apache-2.0（[LICENSE-APACHE-2.0](LICENSE-APACHE-2.0)）
- 其他组件与桌面端依赖见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## 名称说明

`StarRailAxis` 这个名字沿用自项目早期的定位——在《崩坏：星穹铁道》里做“排轴”（行动轴）和机制计算。后来这些功能已移除，只保留自动化部分，名称继续作为项目名使用。中文副标题使用“星穹自动化”。

## 致谢

- [MaaFramework](https://github.com/MaaXYZ/MaaFramework) — 图像识别与自动化框架
- [MaaFwApp](https://github.com/Aliothmoon/MaaFwApp) — Android 应用外壳
- [MaaMeow](https://github.com/Aliothmoon/MAA-Meow) — 通知、焦点岛和虚拟屏相关实现参考
- [scrcpy](https://github.com/Genymobile/scrcpy) — Android 系统服务反射与虚拟显示相关代码
- [Shizuku](https://github.com/RikkaApps/Shizuku) — 无 root 权限的特权服务
