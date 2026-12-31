# Block Tool Tags Fix (`block_tool_tags_fix` 1.0.0)

- **运行端（Side）**：**双端通用（`environment: "*"` — 服务端与客户端均需安装）**
- **前置依赖**：仅 `Minecraft 26.4.x` + `Fabric Loader >= 0.20.0`（零额外第三方库依赖）

## 解决的问题

1. **修复方块替换系 Mod 工具挖不动 & 破坏后直接消失无掉落（服务端 + 客户端）**：
   - `Easy Anvils`、`Easy Magic`（附魔台）、`Visual Workbench`（工作台）、`Diagonal Fences / Walls / Windows` 将原版方块替换为 `<mod>:minecraft/<block>`，继承了原版 `requiresCorrectToolForDrops = true`（如附魔台、铁砧、石墙、铁栏杆），但未提供任何静态 `data/minecraft/tags/block/mineable/*.json`。
   - 上游 `PuzzlesLib` 的 `BlockConversionHelper.copyBoundTags` 仅更新单方块 `Holder.Reference.tags`，未同步写入 `MappedRegistry` 的 `HolderSet.Named` 集合，导致 Dedicated Server 发包（`TagNetworkSerialization`）漏发所有替换方块标签，且在特定重载时序下工具无法加速、破坏附魔台等方块直接消失。
2. **修复客户端 `Roughly Enough Items (REI 26.4.x)` 进服后清空动态方块标签（客户端）**：
   - 客户端进服约 1 秒后，REI 的后台本地配方回退线程会调用 `TagLoader.loadTagsForRegistry(..., BuiltInRegistries.BLOCK)` 重载纯静态 JSON 标签且不触发 `TAGS_LOADED`，把所有动态复制的挖掘标签清空。本 Mod 注入 `MappedRegistry.refreshTagsInHolders()` 末尾，在任意标签刷新瞬间自动重同步。
3. **补齐漏标模组家具与灯具的挖掘工具标签（服务端 + 客户端）**：
   - 自动为未标记任何挖掘工具的 `Skniro's Furniture` 木质家具（1,732 个方块）和 `Night Lights` 灯具（46 个方块）补齐对应的斧头/镐子加速标签，同时保持毛绒坐垫、普通玻璃与脆弱摆件不被误标。
4. **向下兼容未更新的旧客户端**：
   - 保持替换方块标签集合与源方块 `100%` 一致（`Objects.equals(srcTags, dstTags) == true`），旧客户端连接已打补丁的服务端时 `PuzzlesLib` 不会抛出 `IllegalStateException`。

## 本地编译与测试

无需下载任何外部二进制依赖（自带编译期 ABI Stubs，不会打入产物 JAR，兼容 JDK 21 / JDK 25）：

```bash
./custom-mods/block-tool-tags-fix/build.sh
# 产物：custom-mods/block-tool-tags-fix/build/block-tool-tags-fix-1.0.0.jar
```
