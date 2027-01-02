# 自研伴侣与兼容修复 Mod 目录（`custom-mods/`）

本目录集中存放针对 **Minecraft Java Edition 26.4.1（Fabric 0.20.1 / Java 25）** 联机服与客户端整合包编写的全部自研 Mod。

> **重要部署原则（严格区分运行端）**：
> - **服务端（`/home/mc/server/mods/`）** 只安装 **`纯服务端`** + **`双端通用`** 共 **5 个** 自研 Mod（`easyauth-trusted-subnets`、`universal-graves-void-lava-respawn`、`block-tool-tags-fix`、`mapsyncer-sync-fix` 与 `chat-typing-indicator`），由 `scripts/deploy-debian-x86.sh` 自动编译上传；**严禁**将纯客户端 Mod 放入服务端。
> - **客户端整合包（`Beijing-Survival-26.4.1-v2.0.0.mrpack` / AutoModpack 热更新）** 只安装 **`双端通用`** + **`纯客户端`** 共 **8 个** 自研 Mod；**不需要也不应**放入 `easyauth-trusted-subnets` 或 `universal-graves-void-lava-respawn`。

## 自研 Mod 总览与端侧对照表

| 目录名称 | 版本 | `environment` | 服务端安装 | 客户端安装 | 零外部 JAR 直编 | 用途简述 |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| [`easyauth-trusted-subnets`](easyauth-trusted-subnets/) | `1.2.1` | `"server"`（纯服务端） | **必装** | 不装 | 是（内置 Stubs） | Tailscale / 局域网直连自动免密登录（硬拒绝 `127.0.0.1` 保公网 FRP 强制认证）、Carpet 假人 LuckPerms 预加载、EasyAuth 混合正版认领防伪造 UUID 误锁回滚与旧密码清理，以及修复 MC 26.4.1 `forced-offline-uuid` 替换过晚导致 AutoModpack/白名单误拒正版玩家 |
| [`universal-graves-void-lava-respawn`](universal-graves-void-lava-respawn/) | `1.0.0` | `"server"`（纯服务端） | **必装** | 不装 | 是（内置 Stubs） | 当玩家掉入虚空（如传送负 Y 坐标、末地掉虚空）或死在岩浆中时，自动将 `Universal Graves` 墓碑跨维度安全转移至玩家的个人重生点（床 / 重生锚，不额外扣充能）或世界出生点，100% 杜绝虚空掉光装备与岩浆深处无法捡尸 |
| [`block-tool-tags-fix`](block-tool-tags-fix/) | `1.0.0` | `"*"`（**双端通用**） | **必装** | **必装** | 是（内置 Stubs） | 修复 Easy Anvils / Easy Magic(附魔台) / Visual Workbench / Diagonal 系列替换方块及 Skniro 木家具、Night Lights 灯具缺失工具标签导致挖不动、手挖直接消失无掉落及客户端 REI 后台清空标签的问题 |
| [`mapsyncer-sync-fix`](mapsyncer-sync-fix/) | `1.0.0` | `"*"`（**双端通用**） | **必装** | **必装** | 是（内置 Stubs） | 修复 `MapSyncer 1.0.6` 进服重复全量下发大地图占带宽问题：剔除 AutoModpack `#amp2=` 地址后缀并无损回迁残留目录、禁止破坏性目录剪切改用按 `serverName` 增量复制、修复进服 `getClientLastSyncTimestamp()` 恒返 `0L` 与 `0` 区块更新后时间戳不推进、无 `sync_timestamps.cache` 时按磁盘现有 `.zip` 计算 `0L:CRC32` 避免重下，并持久化服务端 `05:30` 定时扫描完成状态防止白天重启/无人休眠后重复全盘重扫 |
| [`chat-typing-indicator`](chat-typing-indicator/) | `1.0.0` | `"*"`（**双端通用**） | **必装** | **必装** | 是（内置 Stubs） | 多人聊天框「`<玩家> 正在输入...`」实时指示器：可选握手协议（老客户端不踢出）、联动 `Chat Heads` 渲染玩家皮肤头像与 `Styled Nicknames` 彩色/渐变昵称、自动屏蔽 `/` 指令输入（防泄露 `/login`、`/msg`、`/tp`）与 `EasyAuth` 未认证会话/Carpet 假人，同时支持普通键盘聊天框、`Controlify` 虚拟键盘与局域网手机网页打字 |
| [`xaero-default-server-waypoint`](xaero-default-server-waypoint/) | `1.0.0` | `"client"`（纯客户端） | 不装 | **必装** | 是（内置 Stubs） | 按 `B` 或大地图新建标点时自动接管并跳转到 `Server Waypoint` 全服共享标点界面 |
| [`diagonal-windows-continuity-compat`](diagonal-windows-continuity-compat/) | `1.0.0` | `"client"`（纯客户端） | 不装 | **必装** | 是（内置 Stubs） | 修复 `Diagonal Windows` 45° 斜向玻璃板与 `Continuity` 连接材质 / `SPBR` PBR 贴图冲突及新旧玻璃板接缝剔除 |
| [`tweakeroo-smart-tool-switch`](tweakeroo-smart-tool-switch/) | `1.0.0` | `"client"`（纯客户端） | 不装 | **必装** | 是（内置 Stubs） | 将自动切工具统一归口至 `Tweakeroo` 原生 `tweakToolSwitch` 开关控制（关闭时绝不触发），并增强「手头已拿合适工具不抢切 + 稳持 LRU 快捷栏记忆 + `0` 硬度草/花/火把不乱切剑 + 无对应工具不误切耗耐久」，完整兼容 Tweakeroo 耐久阈值、忽略槽位与背包提工具 |
| [`toms-storage-controlify-compat`](toms-storage-controlify-compat/) | `1.0.0` | `"client"`（纯客户端） | 不装 | **必装** | `--test-only` 直跑单测；打包需客户端库 | 为 `Tom's Simple Storage Mod` 存储/合成终端、档案柜、配置器提供完整 `Controlify` 手柄操控 |
| [`controller-qol-compat`](controller-qol-compat/) | `1.6.4` | `"client"`（纯客户端） | 不装 | **必装** | `--test-only` 直跑单测；打包需客户端库 | 主机级手柄与生存/生电 QoL 合集：长按 `LB` 9 格轮盘、`B` 切回上一格、推满疾跑/`L3` 立退慢走、工作台/附魔台/村民/切石机/REI/Client Sort/Xaero 地图与 MaLiLib（Litematica/Syncmatica/MiniHUD/Tweakeroo）全手柄直操与图标提示、生电快捷中控台（含一键切换 Tweakeroo `tweakToolSwitch`）与 Easy Place V3/V2 / 木棍扳机桥接、Syncmatica 首次进服 `schematics/sync` 自动建目录修复、可选局域网手机 MC 风格网页打字（支持与 `chat-typing-indicator` 双向联动显示正在输入）与一键截图/纯净无 UI 重拍分享（支持 Mod Menu 游戏内设置与扫码直连，默认关闭） |
