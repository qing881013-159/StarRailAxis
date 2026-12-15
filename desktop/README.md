# StarRailAxis 桌面端

本目录是 StarRailAxis 仓库中的 Windows 桌面端，把 Android 版的“任务编辑 + 用户任务 + 自动启动任务”搬到 Windows 电脑上，直接操作 **电脑版《崩坏：星穹铁道》客户端**。手机端在仓库根目录。

- 语言与界面：Python + PySide6
- 抓屏、模板匹配、点击与滑动：MaaFramework 6.0.0 的 Win32 控制器
- 许可：AGPL-3.0（原 Android 工程 StarRailAxis / MaaFwApp 的延续）；第三方组件与游戏美术素材声明见仓库根目录 `THIRD_PARTY_NOTICES.md` 和 `README.md`。

## 功能和原版的对应关系

| Android 版 | 电脑版 |
|---|---|
| 虚拟屏运行星铁 / 云星铁 | 直接抓取本机的星铁 PC 窗口（StarRail.exe） |
| 启动游戏 / 4 个内置启动任务 | 自动任务页：启动官服、国际服、B服的程序；云·官服打开网页 |
| 任务编辑：实时预览、截图裁剪、保存模板 | 同样保留；预览来自游戏窗口截图 |
| 识别模板并点击、等待、录制滑动 | 同样保留，仍然生成 MaaFramework pipeline |
| 我的任务：保存、运行、重命名、删除 | 同样保留 |
| Shizuku / root、虚拟屏、定时、通知、壁纸 | 桌面端不需要，也没有移植 |

数据仍然保存在 `user_task/data.json` 与 `user_task/templates/`，字段和 Android 版兼容，Android 版的任务可以复制到电脑上继续使用（云星铁任务需要改成桌面服）。

## 运行要求

- Windows 10（建议 1903 及以上）或 Windows 11，64 位
- 已安装 64 位 Python 3.10 或更高版本（安装时勾选 Add Python to PATH）
- 已安装电脑版《崩坏：星穹铁道》
- 首次运行需要联网安装依赖

## 快速开始

1. 把仓库里的 `desktop/` 文件夹复制到 Windows 电脑上（路径尽量不含中文）。
2. 双击 `start.bat`。第一次会自动创建 `.venv`、安装依赖，然后打开程序。
3. 进入 **设置**，为官服 / 国际服 / B 服选择各自的 `StarRail.exe`，或点 **自动检测**。
   游戏已经运行的时候，自动检测会直接读取正在运行游戏的 exe 路径。
4. 回到 **首页**，选择服务器，点 **启动游戏**，等游戏出现后点 **刷新**，确认“已检测到游戏窗口”。
5. 进入 **任务编辑**：
   - 点 **新建任务**，填写任务名，选择目标游戏（云·官服在桌面端不支持自动点击）。
   - 预览会实时显示游戏窗口；调整好游戏画面后点 **截图裁剪**，拖拽选区，输入模板名，**保存并添加步骤**。
   - 需要等待就点 **添加等待**；需要滑动就打开 **录制滑动**，在预览上按住鼠标拖拽。
   - 点 **运行任务** 即可按步骤执行，日志显示在右下方。
6. 在 **我的任务** 里也可以运行、编辑、重命名、删除任务。

## 注意事项（重要）

- **不要最小化游戏窗口**。默认的后台截图方式（FramePool / PrintWindow）支持窗口被遮挡，但最小化时可能截不到画面。
- 如果直接启动 `StarRail.exe` 失败（例如需要启动器更新），可以先用官方启动器打开游戏；桌面端只接管已经在运行的游戏窗口，不依赖它来启动。
- **保持游戏窗口尺寸与宽高比不变**。模板是按“截图长边缩放到 1280”后的画面裁剪的（16:9 即 1280×720）；如果之后改变窗口比例，需要重新裁剪模板。
- **运行时游戏会被置于前台，鼠标会被占用**。默认鼠标方式是 Seize，兼容性最好；运行任务期间不要操作鼠标键盘。也可以在设置里换成后台消息方式（PostMessage / SendMessage），不移动鼠标，但对部分游戏版本可能无效。
- **权限要对等**：如果游戏以管理员身份运行，本程序也要以管理员身份运行，否则输入和截图可能失败。
- **云·官服只支持打开网页**。云游戏在浏览器里运行，桌面端没有适配浏览器窗口抓取与点击。
- 截图方式如果出现黑屏/失败：到 **设置 → 控制器与运行**，把截图方式改为“前台截图”或“全部尝试”，并确保游戏窗口在前台。
- 模板尽量选边缘清晰、有纹理、在画面中唯一的区域；阈值默认 0.80，找不到模板时可以适当降低或重新截图。
- 自动化工具可能与游戏用户协议冲突，请自行评估并承担使用风险。

## 数据目录

Windows 默认为 `%APPDATA%\StarRailAxis\`：

```text
%APPDATA%\StarRailAxis\
├── settings.json           游戏路径、截图/鼠标方式等
└── user_task\
    ├── data.json           任务与模板登记
    ├── templates\          模板 PNG
    └── resources\          运行时生成的 MaaFramework 资源（可删除）
```

设置页有“打开数据目录”按钮。复制 Android 版的数据：把 Android 应用外部私有目录下的 `user_task` 整个文件夹放到上面的位置即可。

## 手动安装/启动（可选）

如果 `start.bat` 遇到问题：

```bat
py -3 -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
.venv\Scripts\python.exe run.py
```

国内网络如果下载慢，可以换源：

```bat
.venv\Scripts\python.exe -m pip install -r requirements.txt -i https://pypi.tuna.tsinghua.edu.cn/simple
```

## 开发与测试

桌面端的核心逻辑（任务存储、pipeline 生成、settings、MaaFramework 端到端流程、PySide6 界面）都有自动化测试。Linux 开发机也能跑，测试里的“游戏窗口”用内存控制器模拟：

```bash
python -m venv .venv
.venv/bin/pip install -r requirements-dev.txt
QT_QPA_PLATFORM=offscreen .venv/bin/python -m pytest -q
```

测试用例：

- `tests/test_core.py`：Android 数据兼容、任务/模板存储、pipeline、设置
- `tests/test_maa_engine.py`：用真实 MaaFramework 6.0.0 + 伪控制器跑模板匹配 → 点击 → 等待 → 滑动
- `tests/test_ui_smoke.py`、`tests/test_ui_flows.py`：PySide6 界面离屏冒烟与编辑流程

Win32 窗口枚举、前景切换与 MaaFramework Win32 控制器只有 Windows 上才能实际验证，发布前需要在 Windows 真机按“快速开始”走一遍。

## 工程结构

```text
starrailaxis/
├── app.py / run.py        应用入口与启动画面
├── models.py / store.py   任务、模板与 data.json
├── pipeline.py            用户步骤 → MaaFramework pipeline
├── maa_engine.py           Win32 控制器、截图、执行、节点日志
├── windows.py             Windows 窗口/进程/前台切换（ctypes）
├── settings.py / targets.py
├── imageutil.py           BGR numpy ↔ QImage
├── assets/                图标与启动图（来自 Android 版）
└── ui/                    首页、自动任务、我的任务、任务编辑、设置
```

## 已知限制 / 后续可以做的

- 只支持 Windows（Win32 控制器）；macOS / Linux 没有适配。
- 仅移植了任务编辑与运行，没有移植 Android 版的定时任务、通知、运行记录归档、悬浮窗、壁纸等外围功能。
- 云游戏只打开网页，不支持控制。
- 没有为 Windows 打包成 exe；目前以 Python + `start.bat` 方式运行。如果后续需要分发，可以用 PyInstaller 打包，但需要把 `maafw` 的 DLL、PySide6 和 Qt 插件一起带上（未在本环境验证 Windows 打包）。
- 没有实现“点击已记住的固定坐标”步骤；需要点击固定位置时可以裁剪该位置的模板并降低阈值，或者后续新增。
