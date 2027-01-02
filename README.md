# debian-x86 Minecraft Java (Fabric 26.4.1) + FRP Reverse Proxy

在低功耗 `debian-x86`（Intel N100 4C4T / 8G RAM / Debian 13）上隔离部署 **Minecraft Java Edition 26.4.1（Fabric 0.20.1）** Vanilla+ 生存服（含服务端性能/远景/地图/安全加固与双端武器 QoL、建筑家具、轻量大仓库扩展），并通过 **FRP (`v0.72.1`, TLS + 独立 Token)** 双入口并行反向代理至**北京公网服务器**（国内玩家）与**阿姆斯特丹 CN2 公网服务器**（海外玩家，如英国），提供稳定低延迟联机。

> **安全说明**：本仓库中的所有密码、FRP Token、公网 IP 均已脱敏为占位符模板（`.env.example` / `*.example`），不包含任何真实凭据或存档数据。

## 架构概览

```mermaid
flowchart LR
    P1["国内 Fabric 26.4.1 客户端"] -- "TCP 25565" --> BJ["北京公网 VPS (frps-mc.service)"]
    P2["海外 Fabric 26.4.1 客户端"] -- "TCP 25565" --> AMS["阿姆斯特丹 CN2 VPS (frps-mc.service)"]
    FRPC1["debian-x86 (frpc-mc.service, uid=mc)"] -- "Outbound TCP 7000 (TLS + Token)" --> BJ
    FRPC2["debian-x86 (frpc-mc-amsterdam.service, uid=mc)"] -- "Outbound TCP 7000 (TLS + Token)" --> AMS
    BJ -- "FRP 隧道回源" --> FRPC1
    AMS -- "FRP 隧道回源" --> FRPC2
    FRPC1 -- "127.0.0.1:25565" --> MC["debian-x86 (mc-server.service, Fabric 26.4.1)"]
    FRPC2 -- "127.0.0.1:25565" --> MC
```

### 核心设计特点
1. **对宿主软路由/代理网络零侵入**：
   - 不改动 `mihomo`、`rpi-dualwan`、`ip rule`、`tailscale`、`ufw` 及 Docker 配置。
   - MC 仅监听回环地址 `127.0.0.1:25565`（游戏）与 `127.0.0.1:25575`（RCON），仅 `frpc` 发起出站 TCP 连接直连公网 `7000` 端口。
   - 如需将 `frpc` 锁定到指定双出口网卡，请参阅 [`docs/egress-routing-spec.md`](docs/egress-routing-spec.md)。
2. **根分区保护与 Cgroup 资源硬隔离**：
   - 仅通过 `apt` 安装 `openjdk-25-jre-headless`（MC `26.4.1` 官方要求 Java 25），所有服务端文件、Mod、FRP 与备份全部存储在独立 `/home/mc` 分区。
   - `mc-server.service` 限制 `CPUQuota=280%`、`MemoryHigh=5000M`、`MemoryMax=5400M`、`Nice=5`（支持最高 20 人同时在线并留足 Java 25 堆外内存余量），保障同机 `mihomo` 与 Home Assistant 稳定运行。
3. **Vanilla+ 优化、远景 LOD、地图/标点/投影全服同步、生电工具、AutoModpack 热更新、昵称/名牌与家具/仓库扩展（69 个服务端 JAR）**：
   - 包含原 32 个纯服务端优化/远景/地图/安全/生存小改善 Mod，新增 24 个功能 Mod + 3 个生电服务端支持 Mod（**Servux**、**Carpet**、**Syncmatica**）+ 1 个客户端热更新托管 Mod（**AutoModpack 5.0.0-rc.12**）+ 2 个自研双端修复 Mod（`block-tool-tags-fix`、`mapsyncer-sync-fix`）+ 4 个共享前置库（覆盖武器/盾牌/附魔/铁砧/三叉戟 QoL、原版风家具与装饰灯具、栅栏/石墙/玻璃板斜向连接、工作台 3D 展示、任意坐下、双层半砖单敲、Tom's Simple Storage 轻量仓库、**Server Waypoint** / **MapSyncer** 地图同步，以及 Litematica/MiniHUD/Tweakeroo/Carpet/Syncmatica 生电生态支持）。
   - **AutoModpack 5.0.0-rc.12 客户端自动热更新托管**：采用 `HOLEPUNCH` 模式复用现有 `25565` 端口（无需新增 FRP 端口或防火墙规则），内置 TLS 证书（`automodpack/credentials` 已纳入备份且不入库）、上行限速 `20 Mbps` 且开启 `fallback-downloads = true`（优先 Modrinth CDN，失败自动回退服务端）；按 `main`（必填核心 38 双端精确白名单 + 6 必装客户端 Mod）/ `performance` / `visuals` / `distant-horizons` / `shaders` / `qol` / `crosshair` / `controller` 八分组下发（其中遥远地平线与动态准星独立为默认装上、可单独取消的 `RECOMMENDED` 分组），严格隔离纯服务端 Mod；过渡期 `require-automodpack = false` + 进服更新提示，兼容未升级老客户端。
   - `EasyAuth` 的 `allowed-custom-packets`（实测 EasyAuth 3.5.3 采用精确 `String.equals()` 匹配而非前缀匹配）已显式放行登录/加入初期所需的完整通道 ID：`minecraft:register` / `minecraft:unregister` / `minecraft:brand`、`servux:litematics` / `servux:hud_metadata` / `servux:structures` / `servux:entity_data` / `servux:tweaks`、`carpet:hello`、`syncmatica:main`、`distant_horizons:message`、`xaeroworldmap:main`、`xaerominimap:main`、`mapsyncer:*`（具体通道）、`server_waypoint:*`（具体通道）、`puzzleslib:*`（具体通道）与 `automodpack:handshake` / `connect` / `live_sync` / `reconfigure` / `server_screen`。
   - 完整服务端版本号与 SHA-512 校验清单见 [`docs/mods-manifest.json`](docs/mods-manifest.json)，客户端增量同步清单见 [`docs/client-mods-manifest.json`](docs/client-mods-manifest.json)。
4. **公网混合正版自动登录、正版占坑锁定与内网/Tailscale 免密登录**：
   - `white-list=true` + `enforce-whitelist=true` + `online-mode=true`（由 `EasyAuth 3.5.3` 接管混合登录：`premium-auto-login=true`、`offline-by-default=false`、`forced-offline-uuid=true`）。
   - 正版玩家通过真实 Mojang `hasJoined` 加密校验后直接免注册免 `/login` 进服，并通过 `forced-offline-uuid=true` 映射回既有离线 UUID（全服存档、白名单、OP、LuckPerms、皮肤、宠物与墓碑 100% 无损保留）；ID 一旦被正版玩家认领即永久标记 `onlineAccount=TRUE`，后续在握手层强制要求 Mojang 验证、彻底禁止离线账号密码登录，仅可通过管理员命令 `/auth markAsOffline <玩家名>` 手动覆写。离线玩家仍正常走 EasyAuth 密码认证。
   - 针对 FRP 本地回环共享来源 IP（`127.0.0.1`），专门设置 `session-timeout=-1` 禁用同 IP 自动免密会话，彻底杜绝会话串号；同时关闭 `enforce-secure-profile=false` 兼容离线登录与强制离线 UUID。
   - 通过自研纯服务端伴侣 Mod **`EasyAuth Trusted Subnets`**（`1.2.1`，源码见 `custom-mods/easyauth-trusted-subnets/`，配置见 `config/easyauth-trusted-subnets.properties`，支持改配置免重启热加载）：
     - 直连 `100.64.0.0/10` / `fd7a:115c:a1e0::/48`（Tailscale）与 `192.168.32.0/24`（本地局域网）的离线玩家自动免密登录；代码层硬性拒绝 `127.0.0.0/8` 与 `::1`，确保经由 FRP 公网入口进服的离线玩家始终强制密码验证；
     - 针对精确类名 `carpet.patches.EntityPlayerMPFake` 在 `JOIN` 前置阶段预加载 LuckPerms 用户并确认跳过 EasyAuth，保证 Carpet 假人不被 LuckPerms/EasyAuth 拦截；
     - 通过 `ServerLoginPacketListenerImplMixin` 监控 `UNKNOWN -> TRUE` 临时正版认领，若客户端未通过 Mojang `hasJoined` 或未过白名单即在登录阶段断开，自动回滚为 `UNKNOWN` 防止伪造 UUID 误锁；正版验证通过进入配置/游戏阶段后永久确认锁定并自动清空 `easyauth.db` 残留的旧离线密码哈希；并在 Mojang `hasJoined` 成功后的 `applyConnectionEncryption` 入口提前应用 `forced-offline-uuid=true` 映射，修复 EasyAuth 3.5.3 在 MC 26.4.1 下替换过晚导致 AutoModpack 与原版白名单用正版 UUID 误拒玩家的问题。
5. **软硬件双层断电防护（USB UPS 动态等待优雅关机 + 30 分钟智能增量快照 + 启动前坏档自检）与每日热备份/凌晨预生成**：
   - **USB UPS 实时数据驱动优雅关服与关机（NUT `nutdrv_qx` + `mc-ups-guard.service`）**：针对 `0665:5161`（Voltronic-QS 协议）USB UPS，通过 NUT 仅绑定回环 `127.0.0.1:3493` / `::1:3493`（零端口暴露，可供同机 Home Assistant 读取）；市电中断（`OB`）10 秒消抖后立即先行执行 RCON `save-all flush` 并通知在线玩家，随后根据实时 `ups.load`、`battery.charge`、`battery.voltage`、`battery.runtime` 动态计算等待时长（`45s ~ 480s`，N100 日常 `~13%` 负载满电等待 8 分钟，高负载自动缩短），中途来电（`OL`）自动取消倒计时；若超时仍未来电或触及任一实时安全底线（电压 `<= 11.40V`、电量 `<= 35%`、预估剩余续航 `<= 180s` 或硬件 `LB` 低电告警），先完整优雅停止 `mc-server.service`（`save-all flush` + `stop` + `sync`），再通过 `upsmon -c fsd` 执行系统关机与 UPS `shutdown.return`（来电自动恢复供电唤醒，设 `POWEROFF_WAIT=90s` 防关机临界来电卡死）。
   - **30 分钟硬链接增量快照（`mc-snapshot.timer`，每小时 `:15` / `:45` 错峰运行）**：仅在有玩家在线或自上次快照后发生玩家活动时触发（无人时不空写 SSD）；执行 RCON `save-off` → `save-all flush` → 对未变动区块硬链接复用、仅复制变动文件、对 SQLite 使用热备份 API → `save-on`，秒级完成并滚动保留最近 **48 份**，配合 `mc-snapshot list / now / restore` 一键回滚。
   - **启动前坏档自检（`mc-preflight.py`）与停服刷盘加固**：`mc-server.service` 启动前自动校验 `world/level.dat`（gzip + NBT 完整性）及 `EasyAuth/easyauth.db` / `world/ledger.sqlite`（SQLite `quick_check`）；若断电写坏 `level.dat` 则留存坏文件并自动从完好的 `level.dat_old` 或最新快照恢复，无有效备选时主动阻断启动避免生成空存档覆写世界。`stop.sh` 升级为 `save-all flush` + `stop` + 最多等待 75 秒 + `sync` 刷盘（`TimeoutStopSec=90`）。
   - `mc-backup.timer` 每日 `04:30` 通过 RCON 执行 `save-off` → `save-all flush` → 打包压缩 `world/`、`whitelist.json`、`ops.json`、`server.properties`、`config/`、`EasyAuth/`、`mods/luckperms/`、`syncmatics/`、`automodpack/credentials`、`automodpack/server.toml`（自动排除可再生的 `DistantHorizons.sqlite*`、`*.sqlite-wal/-shm` 与大体积 `automodpack/server/data/`）→ `save-on`，自动保留最近 7 天归档；30 分钟增量快照 `mc-snapshot.py` 同样纳入 `syncmatics/` 与 `automodpack/{credentials,server.toml}` 持久化保护。
   - `mc-pregen.timer` 每日 `05:00` 错峰启动（`Persistent=false` 防白天重启误触），自动解析所有玩家 NBT 坐标与床位/重生点（`Pos` + `respawn`），仅针对玩家探索到未覆盖边缘的新区域运行 Chunky 预生成（主世界 `2000` 格、下界 `1000` 格、末地 `1500` 格），原地不动则自动跳过；具备玩家上线即中止、90 分钟限时与 30 GiB 磁盘下限保护。

---

## 目录结构

```text
.
├── .env.example                          # 环境变量模板（复制为 .env 后填入真实值）
├── docs/
│   ├── egress-routing-spec.md            # 给双出口/路由配置使用的 frpc 出口锁定说明
│   ├── mods-manifest.json                # 69 个已装服务端 Mod 的版本与 SHA-512 清单
│   └── client-mods-manifest.json         # 客户端同步增量与自研 Mod 清单（含直链与 SHA-512）
├── custom-mods/                          # 自研伴侣与兼容修复 Mod（详见 custom-mods/README.md）
│   ├── README.md                         # 自研 Mod 总览与【纯服务端 / 双端通用 / 纯客户端】部署对照表
│   ├── easyauth-trusted-subnets/         # [纯服务端] Tailscale/LAN 免密、Carpet 假人兼容与正版认领防误锁加固
│   ├── universal-graves-void-lava-respawn/ # [纯服务端] 虚空与岩浆死亡自动将墓碑安全转移至玩家重生点/出生点
│   ├── block-tool-tags-fix/              # [双端通用] 修复替换方块(附魔台/铁砧/斜墙等)与模组家具/灯具缺失工具标签与掉落
│   ├── mapsyncer-sync-fix/               # [双端通用] 修复 MapSyncer 1.0.6 #amp2 目录丢失、进服 0L 时间戳与白天重启重复重扫
│   ├── xaero-default-server-waypoint/    # [纯客户端] 按 B / 地图默认新建标点自动转全服共享同步
│   ├── diagonal-windows-continuity-compat/ # [纯客户端] 修复斜向玻璃板与 Continuity 连接材质 / PBR 贴图冲突
│   ├── tweakeroo-smart-tool-switch/      # [纯客户端] 增强 Tweakeroo 原生 tweakToolSwitch（手头优先 + 稳持 LRU + 防误切耗耐久）
│   ├── toms-storage-controlify-compat/   # [纯客户端] 为 Tom 简单存储终端提供完整 Controlify 手柄操控
│   └── controller-qol-compat/            # [纯客户端] 主机级手柄交互合集 + 生电快捷中控台 + 可选局域网手机网页打字
├── debian-x86/
│   ├── mc/
│   │   ├── server.properties.example     # MC 服务端配置模板
│   │   ├── start.sh                      # Java 25 G1GC 启动脚本
│   │   ├── stop.sh                       # RCON 优雅停服脚本
│   │   ├── mc-cmd.sh                     # 无第三方依赖的 Python RCON 客户端
│   │   ├── mc-whitelist.py               # 离线服安全白名单/OP/密码重置 CLI（自动算离线 UUID v3）
│   │   ├── setup-lp-tp.sh                # LuckPerms 非 OP 传送与地图传送权限一键配置脚本
│   │   ├── backup.sh                     # RCON 一致性热备份脚本
│   │   ├── mc-preflight.py               # 启动前 level.dat & SQLite 坏档自检与自动恢复脚本
│   │   ├── mc-snapshot.py                # 30 分钟硬链接增量快照与一键回滚 CLI
│   │   ├── nightly-pregen.py             # 每日凌晨智能跟踪玩家足迹的 Chunky 预生成脚本
│   │   ├── easyauth/
│   │   │   ├── main.conf                 # EasyAuth 主配置（已针对 FRP 禁用同 IP 免密）
│   │   │   └── extended.conf             # EasyAuth 扩展安全配置
│   │   ├── easyauth-trusted-subnets.properties # Tailscale / LAN 免密 CIDR 白名单配置（支持热加载）
│   │   ├── skinrestorer/
│   │   │   └── config.json               # SkinRestorer 简体中文与默认经典 Steve 皮肤配置
│   │   ├── veinminer/
│   │   │   └── settings.json             # VeinMiner 挖矿连锁配置（潜行单挖、合并掉落、上限 64）
│   │   ├── xaero/
│   │   │   ├── lib-common.cfg            # XaeroLib 配置（开启 everyone_tracks_everyone）
│   │   │   ├── world-map-common.cfg      # Xaero World Map 配置（禁用自定义状态效果保原版兼容）
│   │   │   └── minimap-common.cfg        # Xaero Minimap 配置（禁用自定义状态效果保原版兼容）
│   │   ├── server-waypoint/
│   │   │   └── config.json               # Server Waypoint 全服标点同步配置（关重复 worldId，开全员上传/传送）
│   │   ├── servercore/
│   │   │   ├── config.yml                # ServerCore 20 人调优（动态视距/刷怪稳帧 target-mspt=38 + 实体激活距离）
│   │   │   └── optimizations.yml         # ServerCore 异步区块加载与刻列表缓存优化
│   │   ├── datapacks/
│   │   │   └── beijing_qol_step_up/      # 纯服务端原生 Datapack：手柄/可选 1 格平滑上坡（/trigger stepup，潜行自动恢复 0.6）
│   │   ├── carpet.conf                   # Carpet 规则预置（world/carpet.conf：全员 /player、漏斗计数器、离线 UUID 假人）
│   │   ├── servux.json                   # Servux 权限配置（非 OP 开放结构框/轻松放置/种子史莱姆/容器预览，保护玩家背包隐私）
│   │   ├── styled-nicknames.json         # Styled Nicknames 纯服务端昵称配置（无 # 前缀、上限 24 字、关闭 Tab 抢占）
│   │   ├── tab/
│   │   │   ├── config.yml                # TAB 纯服务端名牌/Tab 列表配置（关广告页眉、条件显示 [昵称] 原ID / 昵称 (原ID)）
│   │   │   └── groups.yml                # TAB 默认组样式（继承 LuckPerms 前后缀 + 昵称条件占位符）
│   │   ├── automodpack/
│   │   │   └── server.toml               # AutoModpack 5.0 托管配置（HOLEPUNCH 复用 25565、8 分组、精确 39 双端 Mod 白名单）
│   │   └── mapsyncer-server.properties   # MapSyncer 大地图增量同步配置（serverName=BeijingSurvival、每日 05:30 定时更新、512 KB/s）
│   ├── frp/
│   │   ├── frpc.toml.example             # 北京公网入口 FRP 客户端配置模板
│   │   └── frpc-amsterdam.toml.example   # 阿姆斯特丹 CN2 入口 FRP 客户端配置模板
│   ├── nut/
│   │   ├── nut.conf                      # NUT standalone 模式与 POWEROFF_WAIT=90s 防电源竞态配置
│   │   ├── ups.conf                      # 0665:5161 USB UPS (nutdrv_qx / voltronic-qs) 驱动与校准配置
│   │   ├── upsd.conf                     # 仅监听 127.0.0.1:3493 / ::1:3493 回环配置
│   │   ├── upsd.users.example            # 本地 upsmon 账号模板（真实密码在宿主自动生成）
│   │   ├── upsmon.conf.example           # NUT upsmon 硬件 LB 兜底监控配置模板
│   │   ├── mc-ups-guard.conf             # 动态等待时间与电压/电量安全底线阈值配置
│   │   ├── mc-ups-guard.py               # 数据驱动 UPS 断电优雅关 MC + 系统关机守护进程与 CLI
│   │   └── mc-ups-shutdown.sh            # upsmon SHUTDOWNCMD 兜底停 MC + 关机脚本
│   └── systemd/
│       ├── mc-server.service             # 带 CPU/内存限制的 MC 服务单元
│       ├── frpc-mc.service               # 北京公网入口 FRP 客户端服务单元
│       ├── frpc-mc-amsterdam.service     # 阿姆斯特丹 CN2 入口 FRP 客户端服务单元
│       ├── mc-ups-guard.service          # UPS 断电动态等待优雅关服与关机守护服务
│       ├── mc-backup.service             # 备份服务单元
│       ├── mc-backup.timer               # 每日 04:30 备份定时器
│       ├── mc-snapshot.service           # 30 分钟增量快照服务单元
│       ├── mc-snapshot.timer             # 每小时 :15/:45 增量快照定时器
│       ├── mc-pregen.service             # 智能预生成服务单元
│       └── mc-pregen.timer               # 每日 05:00 智能预生成定时器
├── debian-beijing/
│   ├── frp/
│   │   └── frps.toml.example             # 北京公网端 FRP 服务端模板（强制 TLS）
│   └── systemd/
│       └── frps-mc.service               # 北京端 FRP 服务端单元
├── vps-amsterdam/
│   ├── frp/
│   │   └── frps.toml.example             # 阿姆斯特丹 CN2 端 FRP 服务端模板（强制 TLS + 独立 Token）
│   └── systemd/
│       └── frps-mc.service               # 阿姆斯特丹端 FRP 服务端单元
└── scripts/
    ├── download-fabric-and-mods.py       # Fabric 26.4.1 与 Modrinth 自动下载+校验脚本
    ├── configure-dh.py                   # Distant Horizons 3.5.0 资源与带宽限流配置脚本
    ├── deploy-debian-beijing.sh          # 北京端 frps 一键部署脚本
    ├── deploy-vps-amsterdam.sh           # 阿姆斯特丹 CN2 端 frps 一键部署脚本
    ├── deploy-debian-x86.sh              # debian-x86 端 MC + frpc + 备份一键部署脚本
    ├── deploy-ups-nut.sh                 # debian-x86 端 NUT 驱动与 UPS 动态等待优雅关机一键部署脚本
    ├── mc-whitelist                      # Mac/本机通用白名单快速 CLI（远端自动走 SSH 转发）
    └── probe-mc-slp.py                   # 公网 Minecraft Server List Ping (SLP) 探测脚本
```

---

## 已装服务端 Mod 清单（Minecraft 26.4.1 / Fabric 0.20.1，共 70 个 JAR）

| 分类 | Mod 名称 | 版本 | 说明 |
| :--- | :--- | :--- | :--- |
| 性能优化 | **Lithium** | `0.27.1+mc26.4` | 优化物理、AI、区块刻，不改原版机制 |
| 性能优化 | **FerriteCore** | `9.0.0` | 降低服务端内存占用 |
| 性能优化 | **ServerCore** | `1.6.2+26.4.1` | 20 人动态视距/刷怪稳帧（`target-mspt=38`）、实体激活距离（`activation-range`）与防冲入未加载区块卡顿 |
| 性能优化 | **Alternate Current** | `1.9.0` | 高效红石粉更新算法 |
| 性能优化 | **Krypton** | `0.3.3` | 服务端网络协议栈底层优化（集成 Velocity Native 加速压缩/加解密） |
| 性能优化 | **Clumps** | `26.4.1.1` | 合并散落经验球为大经验球，消除连锁挖矿与经验塔卡顿 |
| 性能优化 | **Chunky** | `1.5.123` | 后台预生成区块消除跑图卡顿 |
| 远景 LOD | **Distant Horizons** | `3.5.0-26.4.1` | 服务端随玩家动态远景 LOD（解除固定半径 `generationMaxChunkRadius=0`、视距 `384` 区块、2 线程 `0.75` 占比；适配本地晚高峰 50~100 Mbps 上行设单人 `500 KB/s` / 全服总限速 `1800 KB/s`） |
| 地图同步 | **Xaero's World Map** + **Xaero's Minimap** | `1.47.5` / `26.6.4` | 服务端全员实时位置显示（`everyone_tracks_everyone = true`，跨维度/不限距离；禁用自定义状态效果） |
| 地图同步 | **Server Waypoint** + **MapSyncer** + **MapSyncer Sync Fix** | `4.1.1` / `1.0.6` / `1.0.0` | 全服共享标点自动同步进 Xaero 地图（支持 `/wp add`、`/wp upload xaero`、`/wp tp`）；全服已探索大地图区域每日 `05:30` 单线程定时增量更新 + 进服按需同步（`serverName=BeijingSurvival`，自研双端修复 `#amp2=` 目录丢失、进服 `0L` 时间戳误触发与服务端白天重启/无人休眠后重复全盘重扫，已同步最新地图的玩家进服零请求零流量） |
| 性能诊断 | **Spark** | `1.10.203` | 实时 TPS / MSPT / CPU 火焰图分析 |
| 登录认证 | **EasyAuth** + **EasyAuth Trusted Subnets** | `3.5.3` / `1.2.1` | 混合正版自动免密登录 + 正版认领永久锁定（禁止离线密码登录，可由 `/auth markAsOffline` 覆写）+ 离线账号公网强制密码登录；直连 Tailscale / 局域网自动免密（硬拒绝 `127.0.0.1`）；修复 MC 26.4.1 `forced-offline-uuid` 替换过晚与 Carpet 假人 LuckPerms 预加载 |
| 权限管理 | **LuckPerms** + **Vanilla Permissions** | `5.5.98` / `0.4.1+26.4` | 精细权限系统：向非 OP 开放自助 `/tp` 与地图同维/跨维传送，屏蔽 `@e` 实体误操作与其他 OP 指令 |
| 皮肤管理 | **SkinRestorer** | `2.11.1+26.4-fabric` | 纯服务端换肤（优先拉取正版皮肤与披风，非正版回退经典 Steve，支持 `/skin set web` 自定义 PNG 与 `/skin set mojang`） |
| 安全审计 | **Ledger** | `1.3.26` | 方块/容器操作记录与回滚 |
| 生存小改善 | **Universal Graves** + **Void & Lava Respawn Redirect** | `3.14.1+26.4.1` / `1.0.0` | 死亡生成安全墓碑防装备消失；针对掉出世界/虚空（如传送负 Y 坐标、末地掉虚空）与岩浆死亡，自动将墓碑跨维度安全放置到玩家的床/重生锚重生点（或主世界出生点）并同步死亡罗盘，彻底防止虚空吞装备与岩浆无法捡墓 |
| 生存小改善 | **FallingTree** | `26.4.1-25` | 砍树连锁（默认连锁，按住 Shift 潜行单砍） |
| 生存小改善 | **VeinMiner** | `2.14.1` | 挖矿连锁（仅针对 `#c:ores` 矿物 + 镐子；默认连锁、按住 Shift 潜行单挖，合并掉落至首方块、单次上限 64 格、正常消耗耐久与时运/精准采集） |
| 生存小改善 | **RightClickHarvest** | `4.7.2-26.4.x` | 右键收割农作物并自动补种 |
| 生存小改善 | **Double Doors** | `26.4.1-7.6` | 右键双开门 / 活板门 / 栅栏门时自动同步开关相邻门 |
| 生存小改善 | **NetherPortalFix** | `26.4.0.1` | 修复多人服下界传送门往返串门问题 |
| 生存小改善 | **AppleSkin** | `3.0.10+mc26.4` | 服务端同步饱食度/饱和度数据给已装 AppleSkin 的客户端（未装客户端无影响） |
| 生存小改善 | **The Block Keeps Ticking** | `1.3.1` | 离线区块熔炉/酿造台/篝火/农作物/树苗/被动生物时间补算（零后台 CPU 负载） |
| 生存小改善 | **ECL (Easy Chunk Loader)** | `0.2+mod` | 游戏内 `/trigger ecl` 菜单自助开关当前区块真常驻加载，适配漏斗熔炉组与红石合成器流水线 |
| 武器/战斗 QoL | **Better Than Mending** / **Grind Enchantments** / **Bow Infinity Fix** | `2.3.0` / `4.2.2` / `3.5.0` | 蹲下右键直接用经验修补装备、砂轮转出/拆分附魔书、无限弓免带箭（双端全装） |
| 武器/战斗 QoL | **Always Shield** / **Passive Shield** / **Axes Are Weapons** | `1.2.2` / `4.1` / `1.11.0` | 消除举盾延迟、未举盾收起不挡视野、斧头砍怪按 1 点耐久扣减并支持抢夺等附魔 |
| 武器/战斗 QoL | **Easy Anvils** / **Easy Magic** / **Better Tridents** / **Friendly Fire** / **Universal Enchants** / **YDM's Weapon Master** | `26.4.1`~`4.4.4` | 铁砧与附魔台 3D 留存/重摇/告别过于昂贵、三叉戟虚空归位与雨天穿刺、防误伤宠物、放宽附魔互斥、武器背负显示 |
| 建筑与家具 | **Beautify: Refabricated** / **Skniro's Furniture** / **Night Lights** / **Visual Workbench** / **Sit Anywhere!** | `3.7.6` / `1.7.2` / `1.6.1` / `26.4.1` / `3.1.0` | 原版画风室内外装饰、全套实用木质家具、现代/中世纪壁灯挂灯、3D 工作台、任意坐下 |
| 建筑与家具 | **Diagonal Fences / Walls / Windows** / **KleeSlabs** | `26.4.1` / `26.4.0.1` | 栅栏/石墙/玻璃板支持斜向连接；敲双层半砖只敲准星指向的一半 |
| 方块标签修复 | **Block Tool Tags Fix**（自研双端） | `1.0.0` | 修复 Easy Anvils / Easy Magic（附魔台）/ Visual Workbench / Diagonal 系列替换方块及 Skniro 木家具、Night Lights 灯具缺失工具挖掘标签导致挖不动、手挖直接消失无掉落及客户端 REI 清空标签问题（源码见 `custom-mods/block-tool-tags-fix/`） |
| 仓库收纳 | **Tom's Simple Storage Mod** | `26.4-2.13.1` | 原版风轻量大仓库终端，支持全仓搜索与直接合成 |
| 生电辅助 | **Servux** | `0.13.1` | 纯服务端协议支持：向 MiniHUD / Litematica 开放结构刷怪框、种子史莱姆区块（`share_seed=true`）、容器/实体 NBT 预览（`nbt_query_override=true`、`level=0`）与服务端合法 Easy Place（`level=0`），同时保持玩家背包与末影箱隐私（`level=2`） |
| 生电辅助 | **Carpet (`fabric-carpet`)** | `26.4.1+v261219` | 生电核心：全员可用 `/player` 挂机假人（兼容离线 UUID、白名单、EasyAuth 与 LuckPerms）、`/counter` 羊毛漏斗产率统计与 `/profile health` / `/profile entities` 只读卡顿分析（注：服务端同时装有 `Alternate Current` 与 `ServerCore`，常规生电机器完全兼容，极端依赖原版红石粉微更新顺序的机器注意即可） |
| 生电辅助 | **Syncmatica** | `0.3.21` | 双端可选（老客户端仍可正常进服）：全服在线共享 Litematica 投影文件与摆放坐标，存储目录 `syncmatics/` 已纳入每日备份与 30 分钟增量快照 |
| 整合包热更新 | **AutoModpack** | `5.0.0-rc.12` | 客户端自动增量热更新托管：`HOLEPUNCH` 复用 25565 端口（零额外 FRP/防火墙端口）、`20 Mbps` 限速 + Modrinth CDN 优先与服务端回退，按 8 分组精确下发双端与纯客户端文件（遥远地平线与动态准星独立可选，默认勾选）；证书与 `server.toml` 已纳入备份 |
| 昵称与名牌 | **Styled Nicknames** + **TAB** | `1.15.0+26.4` / `6.3.0` | 纯服务端昵称与头顶/Tab 列表联动（零客户端改动、不进入 AutoModpack）：玩家可用 `/nick set <昵称>`、`/nick clear`、`/realname <昵称>`；未设昵称保持干净原 ID，设置后头顶显示 `[昵称] 原ID`、Tab 列表显示 `昵称 (原ID)`，聊天框同步显示昵称 |
| 聊天输入提示 | **Chat Typing Indicator**（自研双端可选协议） | `1.0.0` | 聊天框上方与 HUD 实时显示「`<玩家> 正在输入...`」（由 AutoModpack `main` 组自动热更新，老客户端可照常进服）：联动 `Chat Heads` 显示皮肤小头像与 `Styled Nicknames` 彩色/渐变昵称，自动屏蔽 `/` 指令草稿（如 `/login`、`/msg`、`/tp`）与 `EasyAuth` 未认证会话，完整覆盖键盘、`Controlify` 虚拟键盘与局域网手机网页打字 |
| 前置依赖 | Fabric API / Polymer / JamLib / Fabric Language Kotlin / Balm / Collective / Cloth Config / Forge Config API Port / Puzzles Lib / Prickle | 见 manifest | 自动解析的必需前置库（10 个 JAR） |

---

## 自研伴侣与兼容修复 Mod（`custom-mods/`，严格区分运行端）

完整编译说明与设计细节请参阅 [`custom-mods/README.md`](custom-mods/README.md)。部署时请严格按端侧区分：

- **仅部署到服务端（2 个）**：
  - [`easyauth-trusted-subnets`](custom-mods/easyauth-trusted-subnets/) (`1.2.1`, `environment: "server"`)：Tailscale 与本地局域网自动免密登录（硬拒绝 `127.0.0.1` 确保公网 FRP 强制密码认证）、Carpet 假人（`EntityPlayerMPFake`）LuckPerms 预加载、EasyAuth 混合正版认领防伪造 UUID 误锁回滚与旧离线密码清理，以及修复 MC 26.4.1 下 `forced-offline-uuid=true` 替换过晚问题。
  - [`universal-graves-void-lava-respawn`](custom-mods/universal-graves-void-lava-respawn/) (`1.0.0`, `environment: "server"`)：当玩家因虚空/掉出世界或岩浆死亡时，自动将 `Universal Graves` 墓碑跨维度安全放置到玩家个人重生点（床 / 重生锚）或世界出生点，杜绝虚空建碑失败吞物品与岩浆深处无法取回。
- **服务端 + 客户端双端均需安装（3 个）**：
  - [`block-tool-tags-fix`](custom-mods/block-tool-tags-fix/) (`1.0.0`, `environment: "*"`)：同步并修复替换方块（附魔台、铁砧、工作台、斜向栅栏/石墙/玻璃板）及模组木家具/灯具的挖掘工具标签与服务端战利品掉落，同时防御客户端 REI 后台静态标签重载清空动态标签。`scripts/deploy-debian-x86.sh` 已集成自动编译上传。
  - [`mapsyncer-sync-fix`](custom-mods/mapsyncer-sync-fix/) (`1.0.0`, `environment: "*"`)：修复 `MapSyncer 1.0.6` 客户端 `#amp2=` 邀请后缀导致的地图目录来回剪切清空与全量重下、进服 `getClientLastSyncTimestamp()` 恒返 `0L` 误触发全盘哈希扫描、缺缓存时忽略磁盘现有 `.zip` 以及服务端 `SCHEDULED` 模式白天重启/无人休眠后重复全盘重扫问题；已加入 AutoModpack `main` 组自动热更新。
  - [`chat-typing-indicator`](custom-mods/chat-typing-indicator/) (`1.0.0`, `environment: "*"`)：多人聊天框「`<玩家> 正在输入...`」指示器（联动 `Chat Heads` 头像与 `Styled Nicknames` 彩色昵称，严格屏蔽 `/` 指令与未登录会话，支持键盘、手柄虚拟键盘与手机网页打字双向联动）；已加入 AutoModpack `main` 组自动热更新。
- **仅打包进客户端整合包 / AutoModpack 热更新（5 个，服务端严禁安装）**：
  - [`xaero-default-server-waypoint`](custom-mods/xaero-default-server-waypoint/) (`1.0.0`, `environment: "client"`)：按 `B` 或大地图默认新建标点时自动接管并跳转至全服共享标点新建界面。
  - [`diagonal-windows-continuity-compat`](custom-mods/diagonal-windows-continuity-compat/) (`1.0.0`, `environment: "client"`)：修复 `Diagonal Windows` 45° 斜向玻璃板与 `Continuity` 连接材质 / `SPBR` PBR 贴图冲突及接缝剔除。
  - [`tweakeroo-smart-tool-switch`](custom-mods/tweakeroo-smart-tool-switch/) (`1.0.0`, `environment: "client"`)：将自动切工具完全交由 `Tweakeroo` 的 `tweakToolSwitch` 开关控制（关闭时 100% 不触发），并在开启时为 Tweakeroo 注入「手头已拿合适工具不抢切 + 稳持 LRU 快捷栏记忆 + `0` 硬度秒破草/火把不切剑 + 无匹配工具不误切耗耐久」增强逻辑（已加入 AutoModpack `qol` 组热更新）。
  - [`toms-storage-controlify-compat`](custom-mods/toms-storage-controlify-compat/) (`1.0.0`, `environment: "client"`)：为 `Tom's Simple Storage Mod` 全系列终端界面提供 `Controlify` 手柄适配。
  - [`controller-qol-compat`](custom-mods/controller-qol-compat/) (`1.6.4`, `environment: "client"`)：主机级手柄交互增强（长按 `LB` 9 格轮盘、`B` 切回上一格、推满疾跑/`L3` 立退慢走、全套容器/工作台/附魔台/村民/切石机/REI/Client Sort/Xaero 大地图及 MaLiLib 生电面板手柄直操与图标提示，生电快捷面板底栏可直接切换 Tweakeroo `切工具: 开/关`），以及默认关闭的可选局域网手机 MC 风格网页打字输入器（含手机输入法防遮挡滚动锚定、与 `chat-typing-indicator` 双向正在输入联动、一键远程游戏截图/隐藏 UI 纯净重拍与长按/系统分享）。

---

## 快速复现部署

1. 复制 `.env.example` 为 `.env`，填入公网 VPS IP、随机强 Token（`openssl rand -hex 24`）及 RCON 密码。
2. 在北京公网 VPS 云安全组放行 `7000/tcp` 与 `25565/tcp`。
3. 部署北京端 `frps`：
   ```bash
   ./scripts/deploy-debian-beijing.sh debian-beijing
   ```
4. 部署 `debian-x86` 端 MC + `frpc` + 每日备份：
   ```bash
   ./scripts/deploy-debian-x86.sh debian-x86
   ```
5. （可选）接入 USB UPS 后部署 NUT 驱动与断电优雅关机守护：
   ```bash
   ./scripts/deploy-ups-nut.sh debian-x86
   ```
6. 端到端公网协议探测验证：
   ```bash
   python3 scripts/probe-mc-slp.py <BEIJING_PUBLIC_IP> 25565
   ```

---

## 日常运维命令（在 `debian-x86` 执行）

```bash
# 快速白名单 / OP / EasyAuth 密码管理（自动计算离线 UUID v3 并热重载，避免正版同名冲突）
# 在 debian-x86 直接执行 `mc-whitelist ...`，在 Mac 本机执行 `./scripts/mc-whitelist ...`：
mc-whitelist list                         # 查看白名单、UUID、OP 与在线状态
mc-whitelist add Alice Bob                # 一次加多人到白名单并自动热重载
mc-whitelist add Alice --op               # 加白名单并设为 4 级 OP
mc-whitelist rm Alice                     # 移出白名单
mc-whitelist sync                         # 体检并自动修复误写入的正版 UUID v4
mc-whitelist reset-pw Alice               # 重置玩家 EasyAuth 密码（允许重新 /register）

# 自定义皮肤（SkinRestorer，玩家在游戏内聊天框执行）
# /skin set web classic "<PNG图片直链>"   # 宽臂自定义皮肤
# /skin set web slim "<PNG图片直链>"      # 细臂自定义皮肤
# /skin set mojang <正版玩家名>           # 套用正版皮肤
# /skin set collection steve              # 切回默认经典 Steve

# 区块常驻加载、手柄平滑上坡与生电命令（玩家在游戏内聊天框执行）
# /trigger ecl                            # 打开可点击菜单：添加/移除当前区块强加载、开关常驻雷达提示
# /trigger stepup                         # 自助开关 1 格平滑上坡（1.05 步高，潜行时自动回退原版 0.6 防误迈边沿）
# /player <假人名> spawn / kill           # Carpet 召唤/收回挂机假人（支持 attack continuous / use 等动作）
# /counter [颜色] [reset]                 # Carpet 羊毛漏斗产率计数器查询与重置
# /profile health / /profile entities     # Carpet 只读 MSPT 与实体卡顿分析（26.4.1 已从 /tick 迁移至 /profile）

# 闲时预生成区块（减少探索跑图时的 CPU 尖峰，支持 pause/continue/limit/trim）
/home/mc/server/mc-cmd.sh "chunky quiet 60"
/home/mc/server/mc-cmd.sh "chunky world minecraft:overworld"
/home/mc/server/mc-cmd.sh "chunky shape circle"
/home/mc/server/mc-cmd.sh "chunky center 0 0"
/home/mc/server/mc-cmd.sh "chunky radius 4000"
/home/mc/server/mc-cmd.sh "chunky start"
/home/mc/server/mc-cmd.sh "chunky progress"

# 查看/试跑每日凌晨智能预生成（dry-run 不启动真实任务）
sudo -u mc /home/mc/nightly-pregen.py --dry-run
systemctl list-timers mc-backup.timer mc-pregen.timer

# 增量快照查看、手动拍摄与一键回滚（保留最近 48 份，无人时不写盘）
mc-snapshot list                          # 查看所有增量快照与真实增量占用
mc-snapshot now                           # 立刻强制拍一份增量快照
sudo mc-snapshot restore latest --stop-server   # 停服并一键回滚到最新快照（自动留存当前现场）

# UPS 实时状态、当前负载下的动态等待预算与断电策略自检
mc-ups status                             # 查看市电/电池实时电压、负载与当前动态等待时长
mc-ups simulate                           # 运行不同负载/电压跌落/LB 场景下的干跑决策表自检
upsc ups@127.0.0.1                        # 查看 NUT 原始传感器键值（同机 HA 可连 127.0.0.1:3493）
sudo journalctl -u mc-ups-guard -u nut-monitor -n 30 --no-pager

# 服务控制与手动备份
sudo journalctl -u mc-server -f
sudo journalctl -u mc-snapshot -n 30 --no-pager
sudo journalctl -u mc-pregen -n 50 --no-pager
sudo systemctl restart mc-server
sudo systemctl start mc-backup.service
systemctl list-timers mc-backup.timer mc-snapshot.timer mc-pregen.timer
```
