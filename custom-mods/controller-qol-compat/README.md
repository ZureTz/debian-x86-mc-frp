# Controller QoL Compat (`controller_qol_compat` 1.6.4)

- **运行端（Side）**：**纯客户端（`environment: "client"` — 仅放入客户端整合包 `mods/`，服务端请勿安装）**
- **前置依赖**：`Minecraft 26.4.1` + `Fabric Loader >= 0.20.0` + `Fabric API` + `Controlify`
- **可选联动**：`Mod Menu`（游戏内配置界面与扫码配对二维码）、`Chat Typing Indicator`（手机网页聊天打字与全服「正在输入...」双向同步）、`MaLiLib`、`Litematica`、`Syncmatica`、`MiniHUD`、`Tweakeroo`、`Xaero's World Map`、`Xaero's Minimap`、`Server Waypoint`、`Roughly Enough Items (REI)`、`Client Sort`、`Easy Magic`、`Tom's Simple Storage Mod`

## 核心功能

1. **主机级 HUD 快捷栏轮盘与移动/瞄准手感优化**：
   - **长按 `LB`（≥0.18s）** 呼出不中断跑动的 GTA / 大表哥同款 9 格武器轮盘，右摇杆选格松手即切；短按 `LB` 切上一格；游戏内按 `B` 键一键切回上一手持格。
   - **推满左摇杆自动疾跑 + `L3` 即时切回慢走**：解决原生疾跑开关过敏感与疾跑中按 `L3` 无法即时退回步行的问题。
   - **轻度敌对生物准星粘滞减速**：仅在视线无遮挡瞄准敌对怪物时平滑降低右摇杆角速度，不锁头、不穿墙。
2. **自动切工具统一归口至 Tweakeroo（`tweakToolSwitch`）**：
   - 自 `1.6.2` 起移除 `controller_qol_compat` 内独立的无开关自动切工具逻辑，统一由 `Tweakeroo` 的 `tweakToolSwitch` 开关 + [`tweakeroo-smart-tool-switch`](../tweakeroo-smart-tool-switch/) 接管（关闭 `tweakToolSwitch` 即彻底不切工具）；手柄玩家可在「生电快捷面板」底栏一键切换 `切工具: 开/关`。
3. **全界面手柄直操与贴边动态图标提示**：
   - **工作台 / 容器 / Client Sort / Tom 终端 / REI**：悬停按 `L3` 查配方、长按 `L3` 查用途；REI 配方界面按 `Y` 一键填满；工作台按住 `X` 平铺、`RT` 全部合成、`LT` 合 1 个、`R3` 清空；箱子与背包 `LB` 一键整理、`RB` 匹配入箱；修复右侧 REI 大合成表右摇杆翻页过灵敏问题。
   - **村民交易 / 切石机 / Easy Magic 附魔台**：`LB / RB` 切换条目、`RT` 一键批量交易/切石/附魔、`Start` 刷新附魔词条。
   - **Xaero 大地图与路径点列表**：右摇杆丝滑平移与缩放、`Y` 一键传送、`RB` 新建共享标点；路径点菜单十字键上下切换无需挪光标即可直接按 `A` 传送，`LB / RB` 切换标点分组；修复虚拟键盘快捷键（`Y` 空格、`X` 退格、`L3` 大小写）与新建标点实时刷新。
4. **可选局域网手机 Minecraft 风格网页打字输入器（默认关闭，支持 Mod Menu 游戏内设置与扫码直连）**：
   - 配置文件 `config/controller_qol_compat.json` 默认 `mobileWebInputEnabled: false` 且 `mobileWebInputPin: ""`。
   - **游戏内图形设置页**：在 `选项 → 模组 (Mod Menu) → Controller QoL Compat`（或虚拟键盘左上角 `⚙ 设置` 按钮）中可免重启一键开启/关闭 HTTP 服务、修改端口、自定义或随机刷新 PIN 码、在局域网 Wi-Fi 与 Tailscale 组网地址间切换，并直接在屏幕右侧渲染**扫码直连二维码**（手机相机一扫免输 IP 和 PIN 直连）。
   - 仅放行本机回环、局域网（RFC1918）与 Tailscale（`100.64.0.0/10` / ULA）网段并通过常量时间 PIN 校验；支持实时双向同步聊天框、命令框、告示牌、铁砧、搜索框文字，以及 **Brigadier 命令 / 玩家名 / REI 中文物品名黄字自动补全与 Tab 键切换**；针对 iOS Safari / Android 软键盘通过 `visualViewport` + `ResizeObserver` 锚定可视区与底部滚动位置，彻底杜绝弹出输入法吞底部聊天记录。
   - **一键游戏截图、隐藏 UI 纯净重拍与手机分享**：手机网页顶栏内置 `📷 截图` 与 `🖼` 历史截图入口，点击即可远程截取当前游戏原图（支持一键 `✨ 隐藏UI重拍` 自动隐藏 HUD 截取无准星/物品栏纯净光影风景图并即时恢复 HUD，亦会自动感知手柄/键盘刚截的新图弹出查看横幅），支持系统分享面板（`navigator.share`）、长按图片直发微信/存相册、原图下载与一键填入当前坐标。

5. **生电模组（Litematica / Syncmatica / MiniHUD / Tweakeroo）全套手柄深度适配与自愈修复**：
   - **MaLiLib 全家族屏幕原生手柄支持**：为 Litematica、Syncmatica、MiniHUD、Tweakeroo 全部 `GuiBase / GuiListBase / GuiConfigsBase` 界面提供虚拟鼠标自动启用、右摇杆丝滑滚动、`LT/RT` 翻页、`LB/RB` 切换配置标签页、`X` 模拟右键切开关/枚举、`A` 点击或编辑文本框自动拉起屏幕虚拟键盘与手机局域网网页同步输入，并在界面标签页及底角动态渲染手柄按键提示。
   - **「生电快捷中控台」与游戏内扳机桥接**：在 `Controlify` 轮盘菜单（`D-Pad ↓`）新增「生电中控台」，免记组合键一键开关投影渲染、轻松放置（Easy Place）、木棍选区工具、切换分层与层高、沿视线微调投影、打开 Syncmatica 共享列表以及 MiniHUD 常用覆盖层（光照/刷怪球/区块边界/史莱姆区块/结构边界）；同时桥接 `LT / RT` 扳机至 Easy Place（支持 Servux V3 协议状态显示、防快速轻点丢失、防原版右键漏触发与按住静音连放）与木棍选点 1/2，并仅在启用时于右下角显示精简状态条。
   - **Syncmatica 0.3.21 首次进服断连自愈**：客户端启动时自动预建 `schematics/sync/` 多级目录，规避上游 `Files.createDirectory` 在全新实例首次连接开启 Syncmatica 的服务器时抛出 `NoSuchFileException` 导致被踢出的问题。

## 本地编译与测试

```bash
# 仅运行全部 6 套纯 Java 数学/安全/补全/二维码/生电手柄逻辑单元测试（无需任何外部 JAR）：
./custom-mods/controller-qol-compat/build.sh --test-only

# 指定客户端实例与启动器 libraries 完整编译打包（自动提取嵌套 META-INF/jars）：
MC_GAME_DIR="/path/to/instance/minecraft" MC_LIBRARIES_DIR="/path/to/libraries" \
  ./custom-mods/controller-qol-compat/build.sh
```
