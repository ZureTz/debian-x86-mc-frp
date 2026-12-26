# `debian-x86` Minecraft + FRP 出口锁定配置规范

本文档提供给负责双 WAN / 策略路由（`rpi-dualwan`、`mihomo` 等）的运维流程或 Agent，用于将 Minecraft FRP 隧道出站流量精确锁定到指定公网出口。

## 1. 需要锁定出口的唯一关键出站流量

- **目标地址**：公网 `frps` 服务器 IPv4 地址（配置在 `/home/mc/frp/frpc.toml` 的 `serverAddr` 字段；字面 IPv4，无 DNS 解析，无 IPv6）
- **目标端口与协议**：`7000/tcp`（TLS 加密 + TCP Mux 长连接，心跳 20s / 超时 60s）
- **连接方向**：仅 `debian-x86` 主动出站（Outbound），**必须直连，不可经过 `mihomo` 代理节点**
- **入站要求**：无。不需要任何 UFW 入站规则，不经过 `tailscale0`。

## 2. 进程 / 用户 / Cgroup 匹配标识

| 维度 | 值 |
| :--- | :--- |
| FRP Systemd Unit | `frpc-mc.service` |
| FRP Cgroup v2 路径 | `/system.slice/frpc-mc.service` |
| FRP 二进制路径 | `/home/mc/frp/frpc` |
| FRP 配置文件路径 | `/home/mc/frp/frpc.toml` |
| 运行用户 / 组 | `mc`（常见系统用户，部署机实测 `uid=997`, `gid=986`，以 `id mc` 为准） |

## 3. 本地回环端口（请勿拦截或劫持 `lo`）

- **MC Systemd Unit**：`mc-server.service`（Cgroup：`/system.slice/mc-server.service`，用户：`mc`）
- **监听端口**：
  - `127.0.0.1:25565/tcp` — Minecraft 游戏服务（`frpc` 本地转发目标）
  - `127.0.0.1:25575/tcp` — RCON 本地管理端口
- **外网依赖**：`online-mode=false`，玩家登录与游戏数据传输完全不依赖 Mojang 外网验证接口。

## 4. 出口锁定修改后的验证步骤

```bash
# 1. 重建 FRP 隧道使新出口规则生效
sudo systemctl restart frpc-mc.service

# 2. 检查本地源 IP 与隧道状态
sudo ss -tunap | grep frpc
sudo journalctl -u frpc-mc.service -n 10 --no-pager
# 期望输出包含: login to server success 与 [mc-java-25565] start proxy success

# 3. 检查北京公网端实际看到的客户端源 IP
ssh debian-beijing 'journalctl -u frps-mc.service -n 10 --no-pager'
# 期望看到: client login info: ip [<锁定出口公网IP>:<port>]
```
