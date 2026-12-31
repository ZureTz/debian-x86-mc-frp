# Xaero Default Server Waypoint (`xaero-default-server-waypoint` 1.0.0)

- **运行端（Side）**：**纯客户端（`environment: "client"` — 仅放入客户端整合包 `mods/`，服务端请勿安装）**
- **配置文件**：`config/xaero-default-server-waypoint.properties`

## 功能说明

零 Mixin 纯客户端伴侣 Mod：当玩家按 `B` 或从 Xaero 大地图右键点击“新建路径点”时，自动解析预设坐标并无缝跳转至 `Server Waypoint` 的全服共享标点新建界面，无需手输 `/wp add` 即可全服同步（按住 `Shift` 打开时可保留创建个人私有标点）。

```bash
./custom-mods/xaero-default-server-waypoint/build.sh
```
