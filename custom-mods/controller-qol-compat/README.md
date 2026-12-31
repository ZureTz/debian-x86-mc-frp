# Controller QoL Compat (`controller_qol_compat` 1.5.0)

- **运行端（Side）**：**纯客户端（`environment: "client"` — 仅放入客户端整合包 `mods/`，服务端请勿安装）**
- **前置依赖**：`Minecraft 26.4.1` + `Fabric Loader >= 0.20.0` + `Fabric API` + `Controlify`
- **可选联动**：`Mod Menu`（游戏内配置界面与扫码配对二维码）、`Xaero's World Map`、`Xaero's Minimap`、`Server Waypoint`、`Roughly Enough Items (REI)`、`Client Sort`、`Easy Magic`、`Tom's Simple Storage Mod`

## 核心功能

1. **主机级 HUD 快捷栏轮盘与移动/瞄准手感优化**：
   - **长按 `LB`（≥0.18s）** 呼出不中断跑动的 GTA / 大表哥同款 9 格武器轮盘，右摇杆选格松手即切；短按 `LB` 切上一格；游戏内按 `B` 键一键切回上一手持格。
   - **推满左摇杆自动疾跑 + `L3` 即时切回慢走**：解决原生疾跑开关过敏感与疾跑中按 `L3` 无法即时退回步行的问题。
   - **轻度敌对生物准星粘滞减速**：仅在视线无遮挡瞄准敌对怪物时平滑降低右摇杆角速度，不锁头、不穿墙。
2. **「手头优先 + LRU 最近使用优先」智能切工具（键鼠与手柄通用）**：
   - 手头已拿可正常挖掘当前方块的工具时不抢切；手拿火把/方块挖方块时优先切回最近真正拿稳使用过的合适工具，并自动避开耐久 `<= 10` 的残血附魔工具。
3. **全界面手柄直操与贴边动态图标提示**：
   - **工作台 / 容器 / Client Sort / Tom 终端 / REI**：悬停按 `L3` 查配方、长按 `L3` 查用途；REI 配方界面按 `Y` 一键填满；工作台按住 `X` 平铺、`RT` 全部合成、`LT` 合 1 个、`R3` 清空；箱子与背包 `LB` 一键整理、`RB` 匹配入箱；修复右侧 REI 大合成表右摇杆翻页过灵敏问题。
   - **村民交易 / 切石机 / Easy Magic 附魔台**：`LB / RB` 切换条目、`RT` 一键批量交易/切石/附魔、`Start` 刷新附魔词条。
   - **Xaero 大地图与路径点列表**：右摇杆丝滑平移与缩放、`Y` 一键传送、`RB` 新建共享标点；路径点菜单十字键上下切换无需挪光标即可直接按 `A` 传送，`LB / RB` 切换标点分组；修复虚拟键盘快捷键（`Y` 空格、`X` 退格、`L3` 大小写）与新建标点实时刷新。
4. **可选局域网手机 Minecraft 风格网页打字输入器（默认关闭，支持 Mod Menu 游戏内设置与扫码直连）**：
   - 配置文件 `config/controller_qol_compat.json` 默认 `mobileWebInputEnabled: false` 且 `mobileWebInputPin: ""`。
   - **游戏内图形设置页**：在 `选项 → 模组 (Mod Menu) → Controller QoL Compat`（或虚拟键盘左上角 `⚙ 设置` 按钮）中可免重启一键开启/关闭 HTTP 服务、修改端口、自定义或随机刷新 PIN 码、在局域网 Wi-Fi 与 Tailscale 组网地址间切换，并直接在屏幕右侧渲染**扫码直连二维码**（手机相机一扫免输 IP 和 PIN 直连）。
   - 仅放行本机回环、局域网（RFC1918）与 Tailscale（`100.64.0.0/10` / ULA）网段并通过常量时间 PIN 校验；支持实时双向同步聊天框、命令框、告示牌、铁砧、搜索框文字，以及 **Brigadier 命令 / 玩家名 / REI 中文物品名黄字自动补全与 Tab 键切换**。

## 本地编译与测试

```bash
# 仅运行全部 5 套纯 Java 数学/安全/补全/二维码光学解码单元测试（无需任何外部 JAR）：
./custom-mods/controller-qol-compat/build.sh --test-only

# 指定客户端实例与启动器 libraries 完整编译打包（自动提取嵌套 META-INF/jars）：
MC_GAME_DIR="/path/to/instance/minecraft" MC_LIBRARIES_DIR="/path/to/libraries" \
  ./custom-mods/controller-qol-compat/build.sh
```
