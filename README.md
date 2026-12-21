# 纸飞机 · 空间飞行

在自己扫描过的真实房间里，轻捏纸飞机、向前甩手并松开，让飞机自然滑翔。真实家具参与碰撞；单次挑战、累计路程、金币、换机和升级组成游戏循环。玩法灵感来自 Paper Plane Fly the World。

## 本轮改进

- 新手提示按“靠近 → 轻捏 → 前甩松手”推进；有效的短水平飞行才完成首次投掷。
- 一次飞行的挑战目标依次为 0.5、1、1.5、2、3、4、5 米，每次达成只推进一级并奖励额外金币；重生后保留达成反馈。
- 累计 15 米解锁滑翔机，50 米解锁喷气式；金币用于投掷力度与滑翔距离升级。
- 出手使用开指前的实测速度与方向。半开手停顿过久后释放不添加过期动量，松手后不提供空中操控。
- 单一上方跟头 HUD 显示路程、金币、目标和下一步操作，原生商店按需打开。
- 当前飞机位置同时具备真实网格覆盖与可查询的碰撞体后才允许抓取。

## 构建

Kotlin + PICO Spatial SDK BOM **6.2.8**，Android API 35，JDK 17，arm64。配置 Android SDK 后执行：

```bash
./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease
```

APK 位于 `app/build/outputs/apk/internalScan/debug/` 与 `release/`。当前 MR 使用 `internalScan` 变体，需要支持相关空间扫描接口的 PICO OS 环境。Release 使用开发签名供安装验证，正式发布签名和平台审核另行完成。

## 操作

1. 在系统房间标定应用完成真实房间扫描，返回后明确确认完成。
2. 把手靠近身前纸飞机，用拇指和食指轻捏。
3. 在身前空处前甩松手，不用举过头；让飞机自然飞行。
4. 查看路程与挑战反馈，继续投掷，或通过“更多 → 升级商店”换机和升级。

## 验证与材料

[验证摘要](quality/selftest/REPORT.md) · [离线路演排练](quality/competition/pitch/rehearsal.html) · [HUD 状态预览](quality/competition/pitch/hud-preview.html) · [集中真人验收卡](quality/competition/pitch/HARDWARE_REHEARSAL.md)

最终 Debug 通过 115/115 工程短回归，独立玩法候选完成 1801 秒、753 次连续投掷；最终交付只修改一处碰撞提示。Release 启动、原生商店返回、重启存档与安装哈希已核对。

Debug 包包含合成手部输入的自测入口；Release 不包含该入口。在自己的真机完成房间准备后，可运行：

```bash
pico-cli shell am broadcast -a com.example.spatialpaperplane.SELFTEST \
  -n com.example.spatialpaperplane/.quality.SelfTestReceiver --es command run --device <device-serial>
pico-cli shell run-as com.example.spatialpaperplane cat files/selftest.json --device <device-serial>
```

当前读取的是 MeshTrackingManager 的真实网格，系统 Scene Capture 存档绑定仍待接通。工程回归不代替真人投掷手感、实际听感与物理走动对齐验收。正式参赛以主办方允许的提交版本为准。

本项目自编写源码采用 MIT License；PICO SDK 和第三方依赖遵循各自许可。
