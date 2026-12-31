# Tom's Storage Controlify Compat (`toms_storage_controlify_compat` 1.0.0)

- **运行端（Side）**：**纯客户端（`environment: "client"` — 仅放入客户端整合包 `mods/`，服务端请勿安装）**
- **前置依赖**：`Minecraft 26.4.1` + `Fabric Loader >= 0.20.0` + `Controlify` + `Tom's Simple Storage Mod`

## 解决的问题

为 `Tom's Simple Storage Mod` 全系列界面（存储终端、合成终端、档案柜 `Filing Cabinet`、库存配置器 `Inventory Configurator`）提供原生级 `Controlify` 手柄适配：
- 存储槽位、控制按钮、排序/搜索模式弹出菜单与合成终端配方书逐格光标吸附与震动去重；
- `A` 存取整组、`Y` 快速转移（`L3 + Y` 转 1 个）、`X` 取半组或清空搜索框（`L3 + X` 取 1 个）；
- 右摇杆与 `LB / RB` 整页滚动翻页；点击搜索框自动呼出 Controlify 虚拟键盘。

## 本地编译与测试

```bash
# 仅运行纯 Java 几何与滚动单元测试（无需任何外部 JAR）：
./custom-mods/toms-storage-controlify-compat/build.sh --test-only

# 指定客户端实例与启动器 libraries 完整编译打包（自动提取嵌套 META-INF/jars）：
MC_GAME_DIR="/path/to/instance/minecraft" MC_LIBRARIES_DIR="/path/to/libraries" \
  ./custom-mods/toms-storage-controlify-compat/build.sh
```
