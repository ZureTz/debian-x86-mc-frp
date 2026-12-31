# EasyAuth Trusted Subnets (`easyauth-trusted-subnets` 1.1.0)

- **运行端（Side）**：**纯服务端（`environment: "server"` — 仅部署到服务端 `mods/`，客户端请勿安装）**
- **配置文件**：`config/easyauth-trusted-subnets.properties`（支持修改后免重启热加载）

## 功能说明

1. 为 `EasyAuth` 提供基于来源 CIDR 网段的内网 / Tailscale 自动免密登录（默认放行 `100.64.0.0/10`、`fd7a:115c:a1e0::/48` 与本地局域网段），并在代码层**硬性拒绝 `127.0.0.0/8` 与 `::1`**，确保通过公网 FRP 回环隧道进入的所有连接始终强制执行密码认证。
2. 针对 Carpet 假人（精确按类名匹配 `carpet.patches.EntityPlayerMPFake`，绝不放宽普通 `127.0.0.1` 玩家）注册早于 `Event.DEFAULT_PHASE` 的 `ServerPlayConnectionEvents.JOIN` 前置阶段，在 LuckPerms `FabricConnectionListener` 校验前自动通过 LuckPerms API 预加载假人 `User` 并确认跳过 EasyAuth 认证，彻底避免假人因跳过登录前握手被 LuckPerms 踢出。

```bash
./custom-mods/easyauth-trusted-subnets/build.sh
```
