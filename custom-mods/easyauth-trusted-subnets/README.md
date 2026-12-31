# EasyAuth Trusted Subnets (`easyauth-trusted-subnets` 1.0.0)

- **运行端（Side）**：**纯服务端（`environment: "server"` — 仅部署到服务端 `mods/`，客户端请勿安装）**
- **配置文件**：`config/easyauth-trusted-subnets.properties`（支持修改后免重启热加载）

## 功能说明

为 `EasyAuth` 提供基于来源 CIDR 网段的内网 / Tailscale 自动免密登录（默认放行 `100.64.0.0/10`、`fd7a:115c:a1e0::/48` 与本地局域网段），并在代码层**硬性拒绝 `127.0.0.0/8` 与 `::1`**，确保通过公网 FRP 回环隧道进入的所有连接始终强制执行密码认证。

```bash
./custom-mods/easyauth-trusted-subnets/build.sh
```
