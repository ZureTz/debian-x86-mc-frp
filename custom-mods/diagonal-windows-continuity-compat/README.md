# Diagonal Windows Continuity Compat (`diagonal_windows_continuity_compat` 1.0.0)

- **运行端（Side）**：**纯客户端（`environment: "client"` — 仅放入客户端整合包 `mods/`，服务端请勿安装）**
- **前置依赖**：`Minecraft 26.4.x` + `Fabric Loader >= 0.20.0` + `Fabric API`（自动检测 `Diagonal Windows` 与 `Continuity`）

## 解决的问题

1. **修复斜向玻璃板与 Continuity 连接材质 / SPBR PBR 贴图冲突**：
   - `Diagonal Windows` 将玻璃板替换为 `diagonalwindows:minecraft/*_glass_pane`，导致 `Continuity` 无法将其识别为原版玻璃板，连接材质失效并退回带边框的格子玻璃，同时丢失 CTM 的 LabPBR 法线与高光贴图。
   - 本 Mod 为 `DiagonalGlassPaneBlock` 实现 Fabric `FabricBlock.getAppearance(...)`，向渲染材质层透明映射回同属性的原生玻璃板 `BlockState`，同时完整保留 45° 斜窗几何模型。
2. **修复新旧玻璃板接缝重影**：
   - 在 `IronBarsBlock.skipRendering` 中补齐跨变体相邻面剔除（如存档中旧的 `minecraft:glass_pane` 与替换后的 `diagonalwindows:minecraft/glass_pane` 相邻时正常剔除内部接缝面）。

## 本地编译与测试

无需外部二进制依赖（自带编译期 ABI Stubs，兼容 JDK 21 / JDK 25）：

```bash
./custom-mods/diagonal-windows-continuity-compat/build.sh
# 产物：custom-mods/diagonal-windows-continuity-compat/build/diagonal-windows-continuity-compat-1.0.0.jar
```
