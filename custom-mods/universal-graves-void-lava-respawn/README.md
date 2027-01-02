# Universal Graves Void & Lava Respawn Redirect (`universal-graves-void-lava-respawn` 1.0.0)

- **运行端（Side）**：**纯服务端（`environment: "server"` — 仅部署到服务端 `mods/`，客户端零改动、无需热更新）**
- **依赖**：`Universal Graves` (`universal-graves` 3.14.x / MC 26.4.1)

## 解决痛点

1. **虚空 / 掉出世界死亡（如误输负数 Y 传送到 `-124`、末地掉虚空、基岩下方死亡）**：
   - 原版 `Universal Graves` 会将死亡坐标钳制到 `minY`（主世界 `y = -64`），而该高度全是基岩与深板岩，周边无空气可放墓碑，导致创建直接失败并在虚空掉落销毁玩家全部物品。
2. **岩浆死亡（掉进下界岩浆海或主世界深岩浆池）**：
   - 原版 `Universal Graves` 把墓碑放在岩浆深处或岩浆海中央，重生后空手玩家无法在无防火药水情况下取回装备。

## 工作机制

通过 Mixin 拦截 `eu.pb4.graves.other.GraveUtils.createGrave`：
- 仅当检测到 **虚空死亡**（`DamageTypes.FELL_OUT_OF_WORLD` 或 `Y < level.getMinY()`）或 **岩浆死亡**（`DamageTypes.LAVA`、`player.isInLava()`、所在格为岩浆，或站在岩浆表面被烧死）时触发重定向；其余普通死亡完全保持原位建墓碑不变。
- 调用原版只读重生点解析 `player.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING)`（`useCharge=false` **不会额外扣除重生锚充能**）：
  1. 优先在玩家的**个人重生点**（床旁站立点 / 有效下界重生锚旁站立点，支持跨维度，如末地虚空/下界岩浆死后自动转回主世界床边）搜索安全非岩浆格放置墓碑，绝不覆盖床或箱子；
  2. 若床/重生锚失效或被完全封死，自动回退到**主世界出生点**附近安全格；
  3. 极端兜底向上扫描首个空气/可替换格强制落碑，**100% 杜绝因建碑失败导致装备掉虚空消失**，并向玩家发送中文坐标提示（死亡罗盘与 `/graves` 列表自动同步指向新坐标）。

```bash
./custom-mods/universal-graves-void-lava-respawn/build.sh
```
