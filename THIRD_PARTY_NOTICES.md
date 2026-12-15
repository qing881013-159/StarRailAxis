# 第三方代码与组件声明

StarRailAxis 整体以 **AGPL-3.0** 许可证发布（见根目录 `LICENSE`）。仓库中包含或依赖以下第三方项目，它们继续按各自的原始许可证分发。

## MaaFwApp

- 项目地址：<https://github.com/Aliothmoon/MaaFwApp>
- 许可证：AGPL-3.0
- 用途：Android 端应用外壳。StarRailAxis 在其基础上修改，保留原许可证与来源。

## MaaMeow

- 项目地址：<https://github.com/Aliothmoon/MAA-Meow>
- 许可证：AGPL-3.0；其 `third/` 目录中来自 scrcpy 的代码为 Apache-2.0（见下方 scrcpy 声明）
- 用途与位置：运行通知/焦点岛、XMSF 网络控制、进程看活、i18n 检查脚本、`third/` 等代码移植自 MaaMeow，并已按 StarRailAxis 适配和修改。主要位置包括：
  - `app/src/main/java/com/aliothmoon/maafw/notification/live/`
  - `app/src/main/java/com/aliothmoon/maafw/notification/RunProgressSnapshot.kt`
  - `app/src/main/java/com/aliothmoon/maafw/notification/provider/MessageLimit.kt`
  - `app/src/main/java/com/aliothmoon/maafw/remote/internal/ProcessLiveness.kt`
  - `app/src/main/java/com/aliothmoon/maafw/remote/internal/XmsfFirewall.kt`
  - `app/src/main/java/com/aliothmoon/maafw/remote/internal/AppWatchdog.kt`
  - `app/src/main/java/com/aliothmoon/maafw/third/`
  - `scripts/check_i18n_strings.py`
- 修改说明：移植文件已适配本项目包名与界面，并在文件头注明“移植自 MaaMeow”或等价说明。

## MaaFramework / maafw

- 项目地址：<https://github.com/MaaXYZ/MaaFramework>
- 许可证：LGPL-3.0（完整文本见 `LICENSE-LGPL-3.0.md`，并附 GPL-3.0 文本 `LICENSE-GPL-3.0.md`）
- 用途：
  - Android 端通过预编译动态库（`libMaaFramework.so` 等）使用，不包含其源码修改；
  - Windows 桌面端通过 PyPI 包 `maafw==6.0.0` 使用。
- 对应源码请到上游项目获取。若分发包含 MaaFramework 二进制的安装包，请遵守 LGPL-3.0 的声明与可替换要求。

## scrcpy

- 项目地址：<https://github.com/Genymobile/scrcpy>
- 版权：Copyright 2018 Genymobile
- 许可证：Apache-2.0（完整文本见 `LICENSE-APACHE-2.0`）
- 位置：`app/src/main/java/com/aliothmoon/maafw/third/`，经 MaaMeow 导入并修改（调整包名，仅保留 Android 系统服务反射封装等需要部分）。

## Shizuku

- 项目地址：<https://github.com/RikkaApps/Shizuku>
- 许可证：Apache-2.0（完整文本见 `LICENSE-APACHE-2.0`）
- 用途：`app/src/main/assets/shizuku.apk` 随 Android 端分发，未修改。

## Semi Design Icons

- 项目地址：<https://github.com/DouyinFE/semi-design>
- 许可证：MIT
- 用途：`semi-icons` 模块中的图标资源来自 `@douyinfe/semi-icons` / `semi-icons-lab`。

## 桌面端 Python 依赖

- **PySide6**（<https://www.qt.io/qt-for-python>）：LGPL-3.0，界面库。
- **NumPy**（<https://numpy.org/>）：BSD-3-Clause，数值计算。
- 其他依赖及其许可证以 `desktop/requirements.txt` 中各包发布的元数据为准。

## 说明

本项目的名称和用途与米哈游 / HoYoverse 无关，非官方项目。游戏相关的名称、角色和美术资源版权归其权利人所有。


## 游戏美术素材

- 来源：米哈游《崩坏：星穹铁道》公开美术海报与「帕姆展览馆」表情包，用于应用图标、启动图和桌面端展示。相关文件包括 `app/src/main/res/drawable-nodpi/brand_splash.jpg`、`app/src/main/res/mipmap-*/ic_launcher*.webp` 以及 `desktop/starrailaxis/assets/` 下的图片。
- 版权：© 米哈游版权所有。【《崩坏：星穹铁道》素材的权利归米哈游所有，其他内容的相关权利、利益均归各自所有者享有】。
- 使用方式：仅用于非商业粉丝项目展示，不随本项目的 AGPL-3.0 许可授权；本项目与米哈游 / HoYoverse 无关联，也不代表米哈游的授权。
- 官方参考：[《崩坏：星穹铁道》同人衍生作品创作指引 V3.0](https://www.bilibili.com/opus/1089707102255972370)。该指引允许非商业个人二创，但不构成对官方素材的保证或正式授权；如权利人提出要求，我们会移除相关素材。
