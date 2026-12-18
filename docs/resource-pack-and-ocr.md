# StarRailAxis 资源包创建与 OCR 识别点击指南

本文记录如何为 StarRailAxis（MaaFramework + Project Interface V2）创建资源包，并用 OCR 在固定区域识别文字后点击。当前工作区示例基于 1280×720（16:9）后台虚拟屏，游戏为《崩坏：星穹铁道》官服 `com.miHoYo.hkrpg`。

## 1. 资源包目录结构

```
StarRailAxis/
├── pi/                                  # 构建进 APK 的资源包（PI 根目录）
│   ├── interface.json                   # Project Interface V2：任务、选项、预设
│   └── resource/                        # MaaFramework 资源根目录
│       ├── pipeline/                    # 递归读取所有 json 文件
│       │   └── start.json               # 任务流水线节点
│       ├── image/                       # 模板匹配图片（本方案未用）
│       └── model/
│           └── ocr/                     # OCR 模型，文件名固定
│               ├── det.onnx             # 文本检测
│               ├── rec.onnx             # 文本识别
│               └── keys.txt             # 识别字典
├── pi-profile.yaml                      # APK 打包配方（含资源白名单、包名、分辨率预设）
└── docs/
    └── resource-pack-and-ocr.md
```

关键点：

- `interface.json` 里的 `resource[].path: ["./resource"]` 指向 `pi/resource`。
- 打包配方默认包含 `resource/**`，所以 `model/ocr/`、`pipeline/`、`image/` 会一起进 APK。
- `interface.json` 是 PI 根；资源路径相对 `interface.json` 所在目录。
- 运行期应用会把 PI 解包到外部私有目录（见第 8 节），MaaFramework 从那里读取 `resource`。

## 2. 获取 OCR 模型

使用 MaaFramework 官方公共资源（当前采用 `ppocr_v3/zh_cn`，对 18~28px 中文小字测试稳定）：

```bash
mkdir -p StarRailAxis/pi/resource/model/ocr
cd StarRailAxis/pi/resource/model/ocr
for f in det.onnx rec.onnx keys.txt; do
  curl -L --retry 3 \
    "https://raw.githubusercontent.com/MaaXYZ/MaaCommonAssets/main/OCR/ppocr_v3/zh_cn/$f" \
    -o "$f"
done
```

文件大小参考：`det.onnx` 2,423,224 字节，`rec.onnx` 10,654,332 字节，`keys.txt` 26,249 字节。

## 3. interface.json 写法

最小任务定义：

```json
{
  "interface_version": 2,
  "name": "StarRailAxis",
  "label": "星穹自动化",
  "version": "0.4.1",
  "controller": [
    { "name": "ADB", "label": "Android 设备", "type": "Adb" }
  ],
  "resource": [
    { "name": "星铁", "path": ["./resource"], "controller": ["ADB"] }
  ],
  "group": [
    { "name": "基础流程", "label": "基础流程" }
  ],
  "task": [
    {
      "name": "开始游戏",
      "entry": "StartGame",
      "label": "开始游戏",
      "description": "启动游戏，识别到「点击进入」后点击。",
      "controller": ["ADB"],
      "resource": ["星铁"],
      "option": ["客户端类型"],
      "group": ["基础流程"],
      "default_check": true
    },
    {
      "name": "测试",
      "entry": "Test",
      "label": "测试",
      "description": "进入游戏后前往历战余响「寒潮的落幕」并挑战。",
      "controller": ["ADB"],
      "resource": ["星铁"],
      "group": ["基础流程"]
    }
  ],
  "option": {
    "客户端类型": {
      "type": "select",
      "label": "客户端类型",
      "default_case": "官服",
      "cases": [
        {
          "name": "官服",
          "label": "官服",
          "pipeline_override": {
            "StartGame": { "package": "com.miHoYo.hkrpg" }
          }
        },
        {
          "name": "B服",
          "label": "B服",
          "pipeline_override": {
            "StartGame": { "package": "com.miHoYo.hkrpg.bilibili" }
          }
        },
        {
          "name": "国际服",
          "label": "国际服",
          "pipeline_override": {
            "StartGame": { "package": "com.HoYoverse.hkrpgoversea" }
          }
        },
        {
          "name": "云·官服",
          "label": "云·官服",
          "pipeline_override": {
            "StartGame": { "package": "com.miHoYo.cloudgames.hkrpg" }
          }
        }
      ]
    }
  },
  "preset": [
    {
      "name": "测试流程",
      "label": "测试流程（启动游戏并刷历战余响）",
      "description": "依次运行「开始游戏」与「测试」。",
      "controller": ["ADB"],
      "task": [{ "name": "开始游戏" }, { "name": "测试" }]
    }
  ]
}
```

要点：

- `task[].entry` 对应 `pipeline/*.json` 里的根节点名（如 `StartGame`、`Test`）。
- `option` 的 `pipeline_override` 会在运行时覆盖节点字段，例如覆盖 `StartGame.package`。
- `preset` 用于一键创建包含多个任务的配置；只有存在于当前配置并勾选的任务才会被执行。
- 应用里若已有旧配置，新增任务不会自动勾进旧配置：可从「测试流程」预设新建配置，或手动编辑当前配置添加「测试」任务。

## 4. 打包配方 pi-profile.yaml

```yaml
assets: ./pi
app:
  id: starrailaxis
  label: StarRailAxis
display:
  presets:
    - label: 720P
      width: 1280
      height: 720
      dpi: 240
```

- `assets` 指向含 `interface.json` 的那一层。
- `display.presets` 限定后台虚拟屏分辨率。本资源坐标按 1280×720 编写，只保留 720P，避免切到 1080P 后坐标偏移。
- `app.id` 拼成包名 `com.aliothmoon.maafw.starrailaxis`。

## 5. 流水线（Pipeline）基础

一个节点通常包含：

| 字段 | 说明 |
|---|---|
| `recognition` | 识别算法，默认 `DirectHit`；OCR 填 `OCR`，模板匹配填 `TemplateMatch` |
| `expected` | OCR 期望文本，字符串或字符串数组，支持正则（`boost::regex_search`，子串命中即可） |
| `roi` | 固定识别区域 `[x, y, w, h]`；默认全屏；支持负数（从右/下边缘计算），`w/h=0` 延伸至边缘 |
| `threshold` | 识别阈值，OCR 默认 `0.3` |
| `replace` | OCR 文本正则替换，例如 `[["\\s+", ""]]` 去除空白 |
| `action` | 动作：`Click`、`Swipe`、`StartApp`、`DoNothing` 等，默认 `DoNothing` |
| `target` | 点击目标；默认 `true` = 点击本次识别到的框（OCR 文字框/模板框），也可写固定 `[x, y]` 或 `[x, y, w, h]` |
| `target_offset` | 在 `target` 基础上平移 `[dx, dy, dw, dh]` |
| `target_method` | 矩形内取点方式：默认 `Gaussian`，`Center` 固定点中心 |
| `timeout` | 当前节点执行完动作后，等待 `next` 列表识别命中的超时（毫秒），默认 20000；`-1` 表示无限 |
| `on_error` | `next` 等待超时或动作失败后的兜底节点列表 |
| `pre_delay` / `post_delay` | 动作前/后的延迟，默认 200ms |
| `next` | 后继节点列表，按顺序识别并执行第一个命中的节点 |

流程要点：

1. 节点识别命中后先执行动作，再进入 `next` 列表循环识别。
2. `timeout` 属于**当前节点**，控制的是“等待下一个节点被识别到”的时间。
3. 条件分支：把候选节点都放进 `next`，第一个命中者生效；都没命中超时后走 `on_error`。例如：
   - 校验目标标题：`next: ["ClickChallenge"]`，超时后 `on_error: ["ClickCloseWrong"]` 走退出分支。
   - 非必须的弹窗：把弹窗按钮节点与后续按钮节点并列放入 `next`，弹窗出现就点弹窗，否则直接走后续按钮。

## 6. OCR 识别 + 点击的写法

### 6.1 识别文字并点击文字位置

```json
"ClickEnterText": {
  "recognition": "OCR",
  "expected": ["点击进入", "Tap to Enter"],
  "roi": [380, 600, 520, 110],
  "threshold": 0.3,
  "action": "Click",
  "next": []
}
```

- `roi` 固定到底部中间区域，只在该区域做 OCR，避免全屏识别干扰。
- 未写 `target` 时，`Click` 默认点击 OCR 命中文字框内的点。
- `expected` 是正则子串匹配；只要 OCR 文本包含其中一项即命中。

### 6.2 识别一个内容，点击它旁边的按钮

先用标题文字定位，再通过 `target_offset` 平移到同一行的按钮，并用 `target_method: Center` 固定点中心，避免随机点落到按钮外：

```json
"ClickColdEnter": {
  "recognition": "OCR",
  "expected": ["寒潮的落幕"],
  "roi": [540, 210, 620, 170],
  "threshold": 0.3,
  "action": "Click",
  "target_offset": [472, 74, 0, 0],
  "target_method": "Center",
  "timeout": 15000,
  "next": ["VerifyColdTitle"],
  "on_error": ["ClickCloseWrong"]
}
```

在 1280×720 下，`寒潮的落幕` 文本框中心约 `(640, 316)`，右侧同行的`进入`按钮中心约 `(1112, 390)`，故偏移约 `[472, 74, 0, 0]`。如果目标按钮位置与文字框存在固定相对偏移，这种写法比单独 OCR 一堆同名「进入」更可靠。

### 6.3 固定坐标点击无文字图标

图标无文字时用固定 `target`，例如图 2 右上角从右往左第 4 个图标（带红感叹号）：

```json
"ClickGuideIcon": {
  "action": "Click",
  "target": [913, 14, 44, 44],
  "timeout": 15000,
  "next": ["WaitGuidePage"]
}
```

点击框可在 `[x, y, w, h]` 内用高斯取点；建议比图标中心区域稍宽，降低坐标小偏差的风险。

### 6.4 固定区域滑动列表

```json
"ScrollList_1": {
  "action": "Swipe",
  "begin": [280, 500],
  "end": [280, 250],
  "duration": 400,
  "post_delay": 500,
  "timeout": 3000,
  "next": ["ClickHistoryEcho"],
  "on_error": ["ScrollList_2"]
}
```

`begin → end` 为手指拖动方向，向上拖动使列表内容上移、露出下方选项。可连续配置多个 `ScrollList_N` 节点实现多次尝试；某个节点后 `next` 若在 `timeout` 内命中目标 OCR 就不再继续滑。

### 6.5 分辨率与坐标换算

当前资源坐标是 **1280×720（16:9）** 虚拟屏坐标，不是设备全屏截图坐标。设备截图 2712×1220（约 20.2:9）与虚拟屏的关系按 Unity `CanvasScaler Expand`（高度等比缩放 + 边缘/中心锚点）换算：

- 缩放系数 `s = 720 / 1220 ≈ 0.590164`
- 垂直坐标：`y' = y * s`
- 左侧锚定：`x' = x * s`
- 居中锚定（弹窗/居中窗口）：`x' = 640 + (x - 1356) * s`
- 右侧锚定（右上角图标、右上关闭 X）：`x' = 1280 - (2712 - x) * s`

换算前要先判断元素锚点：右上角 HUD 图标和窗口关闭按钮靠右/上锚定；居中的指南窗口按居中锚定；左下角 UID 靠左下锚定。不同分辨率（720P/1080P、前台/后台）不能自动缩放，坐标写死，因此建议固定 720P 后台虚拟屏并重截图核对。

## 7. 当前资源包实际流程

`pi/resource/pipeline/start.json` 共 18 个节点：

### 7.1 开始游戏（entry `StartGame`）

| 节点 | 识别 / ROI | 动作 | 后继 / 超时 |
|---|---|---|---|
| `StartGame` | 默认 DirectHit | `StartApp`（package 由选项覆盖），`timeout: 300000` | `next: ["ClickEnterText", "ClickCloudStartText"]` |
| `ClickEnterText` | OCR，ROI `[380,600,520,110]`，期望 `点击进入` / `Tap to Enter` | 点击识别框 | `next: []` |
| `ClickCloudStartText` | OCR，ROI `[780,540,480,180]`，期望 `开始游戏` / `Start Game` | 点击识别框，`timeout: 300000` | `next: ["ClickEnterText"]`（云游戏点开始后再等点击进入） |

### 7.2 测试（entry `Test`，图 2 → 图 8）

| 节点 | 识别 / ROI / 目标 | 动作 | 后继 / 兜底 |
|---|---|---|---|
| `Test` | 默认 DirectHit，`timeout: 180000` | 等待进入游戏 | `next: ["WaitInGame"]` |
| `WaitInGame` | OCR，ROI `[70,665,200,50]`，期望 `UID` | DoNothing，`post_delay: 800` | `next: ["ClickGuideIcon"]` |
| `ClickGuideIcon` | 固定点击 `target: [913,14,44,44]`，`timeout: 15000` | Click | `next: ["WaitGuidePage"]` |
| `WaitGuidePage` | OCR，ROI `[100,0,360,80]`，期望 `每日实训`/`星际和平指南`/`生存索引` | DoNothing，`post_delay: 800` | `next: ["ClickSecondTab"]` |
| `ClickSecondTab` | 固定点击 `target: [258,94,42,40]`，`timeout: 4000` | Click | `next: ["ClickHistoryEcho"]`；`on_error: ["ScrollList_1"]` |
| `ScrollList_1..3` | DirectHit | Swipe `[280,500] → [280,250]`，400ms，`post_delay: 500`，`timeout: 3000` | `next: ["ClickHistoryEcho"]`；超时依次进入 `ScrollList_2/3/[]` |
| `ClickHistoryEcho` | OCR，ROI `[110,150,340,470]`，期望 `历战余响` | Click，`timeout: 10000` | `next: ["ClickColdEnter"]` |
| `ClickColdEnter` | OCR，ROI `[540,210,620,170]`，期望 `寒潮的落幕` | Click，`target_offset: [472,74,0,0]`，`target_method: Center`，`timeout: 15000` | `next: ["VerifyColdTitle"]`；超时 `on_error: ["ClickCloseWrong"]` |
| `VerifyColdTitle` | OCR，ROI `[580,50,620,120]`，期望 `寒潮的落幕.*历战余响` | DoNothing，`timeout: 8000` | `next: ["ClickChallenge"]` |
| `ClickChallenge` | OCR，ROI `[880,620,330,90]`，期望 `^挑战$`，`replace: [["\\s+",""]]` | Click，`timeout: 30000` | `next: ["ConfirmExhausted", "ClickStartTeam"]` |
| `ConfirmExhausted` | OCR，ROI `[740,420,200,100]`，期望 `确认` | Click，`post_delay: 500`，`timeout: 60000` | `next: ["ClickStartTeam"]` |
| `ClickStartTeam` | OCR，ROI `[930,620,300,90]`，期望 `开始挑战` | Click | `next: []` |
| `ClickCloseWrong` | 固定点击 `target: [1140,22,30,30]`（右上 X） | Click | `next: []` |

逻辑说明：

- 进入页面后先等 `UID` 出现，兼作衔接「开始游戏」任务后的加载等待。
- 图 4 切到图 5 通过左侧列表向上滑；滑到出现「历战余响」即点击。
- 图 5 右侧可能有多个「进入」，用「寒潮的落幕」文字框 + 固定偏移命中它所在行的「进入」。
- 图 6 校验标题命中就点「挑战」；不匹配则 15 秒后在 `on_error` 点右上 X 退出。
- 图 7 次数耗尽弹窗与图 8 队伍界面用并列 `next` 同时等待：有弹窗先点「确认」，然后都会点「开始挑战」。

## 8. 验证方法

### 8.1 JSON Schema 与资源加载

MaaFramework 提供 `tools/pipeline.schema.json`、`tools/interface.schema.json`。可用 Python `jsonschema` 校验（pipeline schema 引用了 `./custom.recognition.schema.json` 和 `./custom.action.schema.json`，需一并下载并解析相对引用）。

实际加载验证（不依赖设备）：

```bash
pip install --target /tmp/maafw-pkgs maafw==6.0.0 jsonschema
PYTHONPATH=/tmp/maafw-pkgs python3 - <<'EOF'
from maa.resource import Resource
r = Resource()
job = r.post_bundle('/root/workspace/StarRailAxis/pi/resource')
job.wait()
print(job.succeeded, r.node_list)
EOF
```

成功时 `node_list` 会包含 `StartGame`、`Test` 及全部节点；模型缺失时会报 `OCRSession not loaded`。

### 8.2 模拟截图端到端测试

用 `CustomController` 返回合成 1280×720 截图，按点击/滑动切换下一张图，可完整验证 OCR、坐标、分支：

- 在 `touch_down`/`click` 里记录点击坐标并切换阶段截图。
- 把 `UID:110810696`、`每日实训`、`历战余响`、`寒潮的落幕`、`挑战`、`确认`、`开始挑战` 等文字画在对应 ROI 内（18~24px 字号，Noto Sans CJK）。
- 跑两遍：正常标题应最终点「开始挑战」；把标题换成其他词并临时降 `ClickColdEnter.timeout`，应在超时后点右上 X。

## 9. 部署到设备

### 9.1 通过 APK 构建（正式方式）

1. 将 `pi/` 和 `pi-profile.yaml` 合并进 StarRailAxis 的 git 仓库。
2. `./gradlew :app:assembleRelease` 或 `:app:installDebug`；版本号由 git 计算，版本变化会更新 `pi.version` 标记并重解资源。
3. 注意：直接写设备的外部目录在更新 APK 后会被新 APK 内的资源覆盖。

### 9.2 Shizuku root 直接写入已安装应用（快速调试）

已安装应用的 PI 不在 `/data/data`，而在外部私有目录：

```text
/storage/emulated/0/Android/data/com.aliothmoon.maafw.starrailaxis/files/pi/
```

同目录还有 `pi.version`（已安装 versionCode，当前为 24）和 `pi.roots`（内容 `interface.json` / `resource`）。`pi.version` 必须与已安装 APK 的 versionCode 相同，否则下次启动会从 APK 重新解包并覆盖手写文件。

在 Shizuku 以 root 运行时可用如下流程：

```bash
PKG=com.aliothmoon.maafw.starrailaxis
BASE=/storage/emulated/0/Android/data/$PKG/files
SRC=/data/user/0/com.aicode/files/projects/default/StarRailAxis/pi  # 容器内工作区在宿主上的路径
cp -a "$BASE/pi" /data/local/tmp/starrailaxis-pi-backup-$(date +%s)
mkdir -p "$BASE/pi/resource/model/ocr"
cp -f "$SRC/interface.json" "$BASE/pi/interface.json"
cp -f "$SRC/resource/pipeline/start.json" "$BASE/pi/resource/pipeline/start.json"
cp -f "$SRC/resource/model/ocr/"{det.onnx,rec.onnx,keys.txt} "$BASE/pi/resource/model/ocr/"

# 新文件需要与原有资源同属主/权限（数值以设备实际为准）
OWNER=$(stat -c '%u:%g' "$BASE/pi/interface.json")
chown -R "$OWNER" "$BASE/pi/resource/model"
chmod 770 "$BASE/pi/resource/model" "$BASE/pi/resource/model/ocr"   # 原目录是 setgid：2770
chmod 660 "$BASE/pi/resource/model/ocr/"*

am force-stop "$PKG"
am start -n $(cmd package resolve-activity --brief "$PKG" | tail -1)
```

注意事项：

- 需要 root（KernelSU/Shizuku root）才能读写外部私有目录并设置属主；`/data/user/0/com.aicode/files/projects/default` 是当前容器工作区在宿主上的路径，其他环境换成自己的文件来源。
- 写入后必须强制停止并重启应用，让它重新读取 `interface.json` 与资源。
- 不要点设置里的「重新解压资源」，也不要更新/重装 APK，否则旧的 APK 内置 `pi` 会覆盖直接写入的内容。
- 重启后确认 `pi.version` 未被改写；新配置可通过 DataStore `/data/data/$PKG/files/datastore/user_configuration.json` 查看当前激活配置与任务勾选。

## 10. 排障：只进入游戏、后续没动作

按优先级检查：

1. **当前配置是否包含「测试」任务且已勾选**：如果配置里只有「开始游戏」，点完「点击进入」任务就结束，不会点图标。可在界面从「测试流程」预设新建配置，或手动把「测试」加入当前配置；也可直接检查 DataStore 文件中的 `configurations[].tasks` 和 `activeConfigurationId`。
2. **后台虚拟屏分辨率是否为 720P**：现有安装包的默认档为 720P；如被切到 1080P 或使用前台模式，本资源固定坐标全部偏移，需重新换算（1080P 约 ×1.5，且前台受设备物理分辨率影响）。
3. **`WaitInGame` 是否识别到 UID**：`Test` 刚启动时会等 `UID`；识别不到会在 180 秒后超时。若游戏内 UID 水印被隐藏、太小或被遮挡，可放宽 ROI（如 `[60,660,260,60]`）、调低 `threshold`（如 0.2），或改用固定区域内的其他稳定文字（如地点名/联机状态）。
4. **`ClickGuideIcon` 坐标是否命中**：无文字图标只能靠像素坐标；如果没点到正确图标，后续 `WaitGuidePage` 会在 15 秒内等不到文字并失败。真机上最好先截一张 1280×720 虚拟屏图核对图标坐标，再更新 `target`。
5. **OCR 是否加载**：检查日志是否有 `OCRSession not loaded`，确认 `model/ocr/{det.onnx,rec.onnx,keys.txt}` 存在且应用可读。
6. **是否被旧资源覆盖**：检查 `pi.version` 是否仍为 24、`interface.json` 和 `start.json` 是否还是新内容；若被重解，按 9.2 重新写入。
