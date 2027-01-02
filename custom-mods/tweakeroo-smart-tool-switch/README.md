# Tweakeroo Smart Tool Switch (`tweakeroo_smart_tool_switch` 1.0.0)

- **运行端（Side）**：**纯客户端（`environment: "client"` — 仅放入客户端 `mods/` / AutoModpack `[groups.qol]`，服务端严禁安装）**
- **前置/联动**：`Minecraft 26.4.1` + `Fabric Loader >= 0.20.0` + `Fabric API` + `Tweakeroo 0.31.3`（通过 `TweakerooMixinPlugin` 动态检测 `tweakeroo`，若客户端未装 Tweakeroo 则自动跳过注入、零报错）

## 设计目的与改进点

将客户端自动切换工具**100% 统一归口到 Tweakeroo 原生 `tweakToolSwitch`（`FeatureToggle.TWEAK_TOOL_SWITCH`）开关**下控制，同时通过 Mixin 接管 `fi.dy.masa.tweakeroo.util.InventoryUtils.trySwitchToEffectiveTool(BlockPos)` 优化切工具体验（键鼠与手柄同样生效）：

1. **完全服从 Tweakeroo 开关**：
   - 当 Tweakeroo 的 `tweakToolSwitch` 为 **关闭（`false`）** 时，**绝不触发任何自动切工具**；
   - 当 `tweakToolSwitch` 为 **开启（`true`）**（或按下 Tweakeroo 的 `toolPick` 快捷键）时，走改进后的 Tweakeroo 切工具逻辑。
   - 键鼠玩家可在 Tweakeroo 配置界面（`X + C` → `Tweak Toggles` → `tweakToolSwitch`）或绑定快捷键随时开关；手柄玩家也可在「生电快捷面板」底栏一键点击 `切工具: 开/关` 切换同一开关。
2. **手头优先（Current-Hand Respect）**：
   - 若当前主手拿的**已经是可正常挖掘该方块且耐久安全的有效工具**（例如刻意手持铁镐挖石头省钻石镐、或手持精准镐/时运镐挖矿、或手持锄头/剪刀打树叶），保持当前手持工具**不强行抢切**；
   - 若手头工具等级不够（例如手持铁镐挖黑曜石）或残血触发耐久保护，自动升级/切换到合适工具。
3. **稳持 LRU 记忆 + Tweakeroo 原生策略兜底**：
   - 仅当快捷栏某格连续拿稳 `>= 8 ticks (0.4s)` 时才记为最近主动使用（快速滚轮/肩键路过不污染记录）；手拿火把/方块开挖时优先切回**最近主动拿过的那把合适工具**；
   - 若多把合适工具尚未主动拿过（`LRU` 相同），自动调用 Tweakeroo 原生 `InventoryUtils.isBetterTool` 按附魔/材质/精准或时运偏好裁决；
   - 若快捷栏无合适工具，自动回退搜寻背包 `9..35` 格并调用 Tweakeroo 原生 `swapToolToHand`（完整遵守 `toolSwitchableSlots`、`toolSwitchIgnoredSlots`、`tweakSwapAlmostBrokenTools` 与 `itemSwapDurabilityThreshold`）。
4. **修复上游 Tweakeroo 误切耗耐久问题**：
   - 跳过空气、不可破坏方块与 `0` 硬度秒破方块（草丛、花、火把、庄稼、红石线等），打草绝不乱切出剑损耗耐久（竹子 `1.0f` 与蜘蛛网 `4.0f` 仍正常切剑/剪刀）；
   - 当背包/快捷栏没有铲子挖泥土、或没有精准采集工具敲玻璃时，保持当前手头物品，不再像上游 Tweakeroo 那样按 `betterMaterial` 误切出下界合金镐/剑以 `1x` 速度白扣耐久。

## 本地编译与单元测试

内置编译期最小 ABI Stubs（打包时自动剔除），无需下载外部 Minecraft 库即可一键编译并运行单元测试：

```bash
./custom-mods/tweakeroo-smart-tool-switch/build.sh
```
