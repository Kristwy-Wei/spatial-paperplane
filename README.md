# Spatial Paper Plane · 纸飞机空间飞行

当前工程版使用 [AI Studio](https://3d.bytedance.net/generate/agent) 生成的三款独立 GLB 飞机，保留纸张材质与折痕、长翼滑翔机及双尾喷气式外形。固定手部瞄准、累计金币自动成长和同步提升的飞行能力已接入；碰撞爆闪、金币飞入 HUD 与机翼折叠继续保留。新模型版在指定真机通过 **169/169** 短回归；Release 启动、飞机切换/返回、进程重启、存档显示和运行时审计通过，独立构建运行内容一致。本轮不运行 30 分钟长稳。真人手感、听感、物理对齐及同版本连续实录仍需体验，详见 [自测证据](quality/selftest/REPORT.md)。

用手捏住纸飞机，在自己扫描过的真实房间里投掷。家具和墙面是障碍物；每次有效飞行都有路程记录和金币结算，积累金币自动升级，并可切换已解锁的飞机。

这是独立编写的 PICO Spatial XR Demo，玩法灵感来自 [Paper Plane Fly the World](https://play.google.com/store/apps/details?id=com.markhorstudio.PaperPlaneFlytheWorld)。三款基础飞机由用户指定的 AI Studio 平台生成，应用保留生成模型与材质，再统一机头方向、尺寸和折叠部件；音效与后续等级折痕在本项目中制作。

## 玩法

新手先完成一个目标：**成功扔出一次**。捏住飞机，看到“已抓住”后，小幅向前推手并松开。之后尝试把飞机落进真实表面的金色圆环，也可利用墙面或家具边缘反弹。平整表面落地、第三次碰撞、到达扫描覆盖边缘或飞满 8 秒会结算并自动重生，没有生命次数和扣分惩罚。经典纸飞机初始可用，累计获得 40 金币自动进化滑翔机、120 金币进化喷气式，240、400、600 金币继续提升投掷响应和滑翔能力；升级不扣金币。


1. 打开游戏，尚未确认完成本房间系统标定时，会自动打开系统房间标定。先按系统流程完成当前房间及家具扫描，再返回游戏。
2. 返回后点“本房间已完成系统标定”，游戏重新读取。飞机当前位置存在有效真实覆盖后即可抓取；帮助说明按需打开，打开时仍可抓取。确认过标定的用户再次启动直接显示游戏；更换房间时使用“更多 → 重新标定房间”。系统标定返回后自动准备，不再要求玩家点击“重新读取房间”。
3. 飞机待机时机翼收拢。把手靠近飞机，用拇指和食指捏住，机翼在约 0.24 秒内展开；飞行保持展开，落地后收拢。
4. 在身前空处向前甩手并松开手指，不用举过头；飞机按松手前速度自然飞行。
5. 墙面和家具边缘最多反弹两次，反弹逐次损失速度，带有小幅随机变化及碰撞动效；平整地面、桌面落地后结算。金色圆环只放在实际测得的平整表面，命中加 8 金币；反弹后命中，每次反弹额外加 4 金币。到达扫描边界或飞行时间结束也会结算并自动重生。路程统计实际水平飞行，落下的高度不计入飞行路程。
结算时 3–8 枚金色视觉金币从飞机飞向 HUD，奖励数字短暂上浮、金币计数轻微放大；金币到账只结算一次，视觉金币没有碰撞体。

6. “更多 → 飞机切换”打开独立原生空间窗口，只切换已解锁的三款飞机；不再显示购买或升级选项。“返回飞行”关闭窗口。

“重新放置飞机”把飞机重新放到当前视线前方；手部跟踪中断会取消抓取。HUD 使用原生 CONTINUOUS 相机锚点，偏移为 `(0, 0.36, -1.2)` 米；抓取时收起“更多”并禁用其入口，减少操控干扰。抓取偏移限制在飞机碰撞体内，轻捏可抓住，快速挥手直接跟随；机头相对抓起时的掌心到捏合点方向固定，完整跟随手部俯仰、偏航和翻滚；开指不会重新定义瞄准方向。手部左右姿态与时间以完整帧共同发布、共同读取；投掷速度使用松手前约 80 毫秒的不同追踪帧，做位置随时间的加权拟合，避免开指回撤与端点抖动；没有固定起步速度，轻放会自然落下。松手后不提供空中操控。扫描网格默认隐藏，游戏不提供二次扫描操作；结果停留 1.2 秒，上次路程在重生后保留。

“房间已就绪”表示用户已确认本房间系统标定，开场再次读取的网格与姿态已加载，并且飞机当前位置存在真实 Mesh 覆盖；不代表房间没有扫描缺口。开场 1.2 秒重采样是应用策略，不是 SDK 的重定位完成保证。明显的头部坐标跳变会暂停并重新读取整份房间数据。扫描存在缺口时，缺口处松手会取消投掷，飞行到缺口边界也会停止。初始网格查询返回空时，应用继续接收后续真实网格，不立即停止扫描服务。

系统标定完成状态来自用户明确确认，独立于网格数量；返回本身不计为完成。该确认只记录当前使用的房间，更换房间需重新标定。保留 Kotlin + BOM 6.2.8，当前使用 `MeshTrackingManager` 的追踪集合；尚未找到该版本可读取 Zen Garden 系统 Scene Capture 存档的公开绑定，不能声称系统存档自动检测已经实现。详见 [学习与应用记录](quality/competition/ZEN_GARDEN_ROOM_STUDY.md)。

## 技术与构建

- Kotlin + PICO Spatial SDK BOM **6.2.8**，Android API 35、arm64。
- 已测试设备：PB3310PGL7130014B / B3110 / PICO OS 0.11.53。
- 手部追踪使用拇指／食指尖距离识别捏合，兼容设备原生 HandPinch 无有效数据的情况。
- `HMDTrackingProvider` 提供头部坐标；飞机和房间 Mesh 使用同一世界坐标和物理世界。
- `convexCast` 检查每个飞行子步的扫掠体积；扫描包围盒与已加载真实网格的不可变三角形快照共同限制飞行覆盖区域，保留凹形扫描缺口；准备阶段接收当前真实网格，首次有效抓取后固定该轮碰撞与覆盖；重读/暂停清理后才重新加载。扫描范围外松手会取消投掷。
- `ObjectAudioComponent` 使滑翔音跟随飞机、随速度和距离变化；撞击声定位到实际接触附近。初始重叠查询提供无效接触点时，使用已停止飞机的位置。音效素材保持 mono PCM，并提升响度、保留峰值余量。
- 金币、最高距离、选机和升级保存在本机，不接 PICO 账号。

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home \
  ./gradlew :app:assembleInternalScanDebug :app:assembleInternalScanRelease
```

`internalScan` 包启用了已有的空间扫描实验接口。参赛真机使用此变体；`standard` 不作为当前 MR Demo 的交付包。Release Demo 使用 Android 开发签名，可安装体验；商店正式发布需要独立发布签名与接口准入。

## 验证

调试包包含独立的自测入口，Release 包不包含该 Receiver。自测输入为**合成手部关节**，运动、碰撞、音频和房间数据使用真机上的实际 SDK：

```bash
adb -s PB3310PGL7130014B shell am broadcast \
  -a com.example.spatialpaperplane.SELFTEST \
  -n com.example.spatialpaperplane/.quality.SelfTestReceiver --es command run
adb -s PB3310PGL7130014B shell run-as com.example.spatialpaperplane cat files/selftest.json
```

当系统将 Spatial 进程的调试广播挂起时，使用 Debug 专属服务启动同一套检查：

```bash
pico-cli shell --device PB3310PGL7130014B -- am startservice \
  -n com.example.spatialpaperplane/.quality.SelfTestService --es command run
```

调试服务不改变游戏窗口，Release 不包含该服务。须检查 `complete=true`、本次 `runId/pid` 与每项 `passed`，不能复用旧报告。历史固定几何候选曾通过 67/67；该结果没有覆盖后来发现的入口问题。当前生成模型工程版 169 项短回归已通过，使用 Debug 专属服务启动；历史 115 项结果只属于上一版。检查包括两只手、三款飞机、真实 Mesh 撞击／重生、飞行路程／边界结算、空间音效、升级、跟踪丢失、扫描范围外释放取消、头部位置／朝向变化时保持世界坐标，以及另一只手不得释放抓取。新增覆盖凹形缺口、网格变换重复性、运行时 ID 匹配、贴着家具松手、暂停特效清理、音频重新加载和房间数据重启。自测不替代真人手势自然度、佩戴舒适度和物理走动后的房间对齐验收。当前候选包为 `artifacts/competition-demo/paperplane-evolution-release-1.0.apk`，已完成本轮工程验收；真人体验单独记录。

当前生成模型版的交付校验（APK、源码、169 项回归、独立构建、Release 和审计）：

```bash
python3 quality/selftest/validate_room_challenges.py --candidate ricochet \
  --debug artifacts/competition-demo/paperplane-evolution-debug-1.0.apk \
  --release artifacts/competition-demo/paperplane-evolution-release-1.0.apk
```

该命令要求当前 169 项真机结果与 Release 验收，已经通过；`--static-only` 仅校验构建材料。

上一版的证据校验只核对上一版 APK、源码、115 项回归及长稳；下面的历史命令不用于当前反弹候选：

```bash
python3 quality/selftest/validate_room_challenges.py \
  --debug artifacts/competition-demo/paperplane-room-challenges-debug-1.0.apk \
  --release artifacts/competition-demo/paperplane-room-challenges-release-1.0.apk
```

本轮暂不运行长稳。调试包仍保留历史连续运行入口。它交替使用两只手和三款飞机，持续检查扫描覆盖、音频、结算、重生、实例数量与特效清理；异常会记录现场查询。结果以 `soak-status` 的当前 `jobActive`、PID 和运行编号为准：

```bash
pico-cli shell am broadcast -a com.example.spatialpaperplane.SELFTEST \
  -n com.example.spatialpaperplane/.quality.SelfTestReceiver \
  --es command soak --es profile mixed --ei seconds 1800 --device PB3310PGL7130014B
pico-cli shell am broadcast -a com.example.spatialpaperplane.SELFTEST \
  -n com.example.spatialpaperplane/.quality.SelfTestReceiver \
  --es command soak-status --device PB3310PGL7130014B
pico-cli shell run-as com.example.spatialpaperplane cat files/soak-status.json \
  --device PB3310PGL7130014B
```

见 [提交说明](quality/competition/SUBMISSION.md)、[自测证据](quality/selftest/REPORT.md) 与 [发布材料核验](quality/competition/PUBLISHING_REVIEW.md)。

发布用图标已替换为纸飞机，最终包声明了手部追踪与 MR 特性。发布图片在本地 `assets/`，源码归档不包含这些上传输入。GitHub 仓库与草稿 PR 已创建，发布图标 JPEG 已准备；真人体验验收及正式参赛提交仍未完成；`vibelab.yaml` 中未确定字段为空，不能直接执行发布。

本项目自编写源码采用 MIT License。PICO SDK、Android 和第三方依赖遵循各自的许可证。

本轮单次目标依次为 0.5、1、1.5、2、3、4、5 米，每次飞行只推进一级并发放一次奖励，重生后保留达成反馈。轻放或只有垂直掉落不完成首次投掷目标；半开手停顿超过 150 毫秒后释放，不沿用过期速度。

[GitHub 源码](https://github.com/Kristwy-Wei/spatial-paperplane) · [草稿 PR](https://github.com/Kristwy-Wei/spatial-paperplane/pull/1) · [路演排练](quality/competition/pitch/rehearsal.html) · [集中真人验收卡](quality/competition/pitch/HARDWARE_REHEARSAL.md)
