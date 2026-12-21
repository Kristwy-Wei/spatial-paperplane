# 纸飞机 · 空间飞行

在自己扫描过的真实房间里，用手捏住纸飞机、向前甩手并松开。飞机自然飞行，真实家具参与碰撞，路程与金币用于换机和升级。

Kotlin + PICO Spatial SDK BOM **6.2.8**，Android API 35，JDK 17，arm64。包含经典纸飞机、滑翔机和喷气式三款机型，两项升级、原生独立商店窗口和本机存档。玩法灵感来自 Paper Plane Fly the World。

## 构建

配置 Android SDK 后运行：

```bash
./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease
```

当前 MR 使用 `internalScan` 变体，需要支持相应空间扫描接口的 PICO OS 环境。Release 使用开发签名供测试安装，正式发布签名与平台审核需另外完成。

## 操作

1. 在系统房间标定应用完成真实房间扫描，返回后明确确认完成。
2. 靠近身前纸飞机，用拇指和食指轻捏。
3. 在身前空处前甩松手，让飞机自然飞行。
4. 查看路程与金币，打开“更多 → 升级商店”换机或升级。

当前使用 MeshTrackingManager 的真实网格，系统 Scene Capture 存档读取尚未接通。合成手部回归验证工程行为；真人投掷自然度、实际听感和物理走动对齐单独验收。

本分支保留已验证的基础版本，后续优化通过单独分支审查。
