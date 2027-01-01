# EasyAuth Trusted Subnets (`easyauth-trusted-subnets` 1.2.1)

- **运行端（Side）**：**纯服务端（`environment: "server"` — 仅部署到服务端 `mods/`，客户端请勿安装）**
- **配置文件**：`config/easyauth-trusted-subnets.properties`（支持修改后免重启热加载）

## 功能说明

1. **内网 / Tailscale 自动免密登录**：为 `EasyAuth` 离线账号提供基于来源 CIDR 网段的自动免密登录（默认放行 `100.64.0.0/10`、`fd7a:115c:a1e0::/48` 与本地局域网段），并在代码层**硬性拒绝 `127.0.0.0/8` 与 `::1`**，确保通过公网 FRP 回环隧道进入的所有离线连接始终强制执行密码认证。
2. **Carpet 假人兼容**：针对 Carpet 假人（精确按类名匹配 `carpet.patches.EntityPlayerMPFake`，绝不放宽普通 `127.0.0.1` 玩家）注册早于 `Event.DEFAULT_PHASE` 的 `ServerPlayConnectionEvents.JOIN` 前置阶段，在 LuckPerms `FabricConnectionListener` 校验前自动通过 LuckPerms API 预加载假人 `User` 并确认跳过 EasyAuth 认证，彻底避免假人因跳过登录前握手被 LuckPerms 踢出。
3. **混合正版认领防误锁与旧密码清理**（配合 `online-mode=true` + `premium-auto-login=true` + `offline-by-default=false` + `forced-offline-uuid=true`）：
   - 通过 `ServerLoginPacketListenerImplMixin` 拦截 `handleHello` 前后状态，监控所有从 `UNKNOWN` 临时转为 `OnlineAccount.TRUE` 的连接；若在进入 `CONFIGURATION` 阶段前断开（如伪造 UUID 导致 Mojang `hasJoined` 失败、未过白名单被踢或中途断线），自动将 `onlineAccount` 回滚为 `UNKNOWN`，杜绝盗版伪造 UUID 或公网扫描器误锁未认领 ID。
   - 仅当玩家真正通过 Mojang `hasJoined` 与白名单并进入 `BEFORE_CONFIGURE` / `PLAY` 后才永久确认正版锁定，同时自动清空数据库内残留的旧离线密码哈希；此后该 ID 在握手层强制走 Mojang 验证、完全禁止离线密码登录，除非管理员手动执行 `/auth markAsOffline <玩家名>` 覆写。
4. **修复 MC 26.4.1 下 `forced-offline-uuid=true` 替换时机过晚的问题**：
   - EasyAuth 3.5.3 仅在 Fabric `ServerLoginConnectionEvents.QUERY_START` 中将正版 `resolvedUserProfile` 替换为离线 UUID，晚于 AutoModpack 登录白名单校验以及 `ServerLoginPacketListenerImpl.tick()` 将旧正版 UUID 压栈传给 `verifyLoginAndFinishConnectionSetup`，导致正版玩家被白名单误拒或拿到错误 UUID。
   - 本 Mod 在 Mojang `hasJoined` 密码学校验成功后的 `applyConnectionEncryption` 入口（`@ModifyVariable`）提前映射离线 UUID，确保线程安全可见，且 AutoModpack、原版白名单、玩家存档、LuckPerms 与客户端全程一致使用既有离线 UUID。

```bash
./custom-mods/easyauth-trusted-subnets/build.sh
```
