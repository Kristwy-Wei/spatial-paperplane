# Spatial Paper Plane · 纸飞机空间飞行

当前版本修复抓取前气球整组闪现，保留气球在真实房间中的位置并原地补回。默认白色粒子尾迹已隐藏，改用实际飞行路径的细线；爆破和穿环空间音更清楚。抓住飞机时显示前三秒的滑翔曲线，依据当前姿态和真实房间预测家具接触、耗能反弹、气球与穿环。静止时标注“参考”，甩手时采用近期实测速度；松手后隐藏，实际飞机仍按真实投掷速度自然飞行。握持点靠近机身中部，抑制微抖和过陡俯仰，平移仍即时跟手。家具上不再显示标记、箭头或文字，真实反弹仍可触发连击和奖励。工程结果见[验证报告](quality/selftest/REPORT.md)，本轮不做30分钟长稳。

用手捏住纸飞机，在自己扫描过的真实房间里投掷。家具和墙面是障碍物；每次有效飞行都有路程记录和金币结算，积累金币自动升级，并可切换已解锁的飞机。

这是独立编写的 PICO Spatial XR Demo，玩法灵感来自 [Paper Plane Fly the World](https://play.google.com/store/apps/details?id=com.markhorstudio.PaperPlaneFlytheWorld)。三款基础飞机由用户指定的 AI Studio 平台生成，应用保留生成模型与材质，再统一机头方向、尺寸和折叠部件；音效与后续等级折痕在本项目中制作。

## 玩法

新手先完成一个目标：**成功扔出一次**。捏住飞机，看到“已抓住”后，小幅向前推手并松开。之后尝试让飞机穿过房间净空中的悬浮金环，也可利用墙面或家具边缘反弹。平整表面落地、到达扫描覆盖边缘或飞满 14 秒会结算并自动重生，没有生命次数和扣分惩罚。经典纸飞机初始可用，累计获得 40 金币自动进化滑翔机、120 金币进化喷气式，240、400、600 金币继续提升投掷响应和滑翔能力；升级不扣金币。


1. 打开游戏，尚未确认完成本房间系统标定时，会自动打开系统房间标定。先按系统流程完成当前房间及家具扫描，再返回游戏。
2. 返回后点“本房间已完成系统标定”，游戏重新读取。飞机当前位置存在有效真实覆盖后即可抓取；帮助说明按需打开，打开时仍可抓取。确认过标定的用户再次启动直接显示游戏。房间就绪时隐藏标定按钮；只有数据不可用时，“更多”显示标定恢复入口。系统标定返回后自动准备，不再要求玩家点击“重新读取房间”。
3. 飞机待机时机翼收拢。把手靠近飞机，用拇指和食指捏住，机翼在约 0.24 秒内展开；飞行保持展开，落地后收拢。
4. 在身前空处向前甩手并松开手指，不用举过头；飞机按松手前速度自然飞行。
5. 只有机头前端有效接触墙面、家具边缘或天花板才触发连续反弹；机翼、机身侧面和机尾擦碰不触发反弹或奖励。反弹逐次损失速度，带有小幅随机变化及叠加动效；平整地面、桌面落地后结算。悬浮金环放在实际测得表面上方的净空中，飞行穿过加8金币；反弹后命中，每次反弹额外加 4 金币。所有结算均保留距离奖励（每米 2 金币）和连击奖励（前 1–6 次累计 2、5、9、14、20、27 金币）。到达扫描边界或飞行时间结束也会结算并自动重生。路程统计实际水平飞行，落下的高度不计入飞行路程。
每次反弹后前 0.1 秒以 28% 时间速度展示，至 0.45 秒平滑恢复；彩色尾迹标出反弹后的路线，接触光圈淡出延长到 0.65 秒。慢动作只改变短时间的运动展示，不增加能量，也不扩大真实扫描覆盖。

结算时 3–8 枚金色视觉金币从飞机飞向 HUD，奖励数字短暂上浮、金币计数轻微放大；金币到账只结算一次，视觉金币没有碰撞体。

6. 点击“⋯”直接在原HUD下方展开飞机切换、玩法和重新放置。原仪表保留，三款飞机直接在这里切换；房间数据不可用时才出现标定恢复入口。点击“收起”折回，抓住飞机也自动收起。没有独立切换窗口。

默认飞机与每次重生位于身前约 38 厘米、头部下方约 22 厘米；按水平朝向放置，必要时在附近避让真实家具。首次房间准备期间会重新确认当前头部位置；空闲飞机持续过低或离开身前时，自动回到附近可拿取处，抓住和飞行时保持原位置。“重新放置飞机”使用同一近身位置；手部跟踪中断会取消抓取。HUD改为透明飞行仪表，常驻路程、气球分数与金币，动作只显示短提示；使用原生 CONTINUOUS 相机锚点，偏移为 `(0, 0.36, -1.2)` 米；抓取时收起“更多”并禁用其入口，房间就绪时隐藏标定按钮，减少操控干扰。握持偏移固定在机身中部，减少夹住机翼形成的长杠杆；保持抓起时的掌心参考方向，压低过陡俯仰并抑制微小抖动，主动转腕仍可调整方向，平移直接跟随手部；开指不会重新定义瞄准方向。手部左右姿态与时间以完整帧共同发布、共同读取；投掷速度使用松手前约 80 毫秒的不同追踪帧，做位置随时间的加权拟合，避免开指回撤与端点抖动；没有固定起步速度，轻放会自然落下。飞机飞回手边时可在8厘米内稳定捏住，再松手投出接力；接力保留实际飞行路程和反弹数，最后统一结算，拿着移动不计路程。飞行外观随距离渐进放大、最多3倍，靠近手时恢复正常；抓取范围、机头扫掠体积与飞行物理不随外观放大。扫描网格默认隐藏，游戏不提供二次扫描操作；结果停留 1.2 秒，上次路程在重生后保留。

“房间已就绪”表示用户已确认本房间系统标定，开场再次读取的网格与姿态已加载，并且飞机当前位置存在真实 Mesh 覆盖；不代表房间没有扫描缺口。开场 1.2 秒重采样是应用策略，不是 SDK 的重定位完成保证。明显的头部坐标跳变会暂停并重新读取整份房间数据。扫描存在缺口时，缺口处松手会取消投掷，飞行到缺口边界也会停止。初始网格查询返回空时，应用继续接收后续真实网格，不立即停止扫描服务。

系统标定完成状态来自用户明确确认，独立于网格数量；返回本身不计为完成。该确认只记录当前使用的房间，更换房间需重新标定。保留 Kotlin + BOM 6.2.8，当前使用 `MeshTrackingManager` 的追踪集合；尚未找到该版本可读取 Zen Garden 系统 Scene Capture 存档的公开绑定，不能声称系统存档自动检测已经实现。详见 [学习与应用记录](quality/competition/ZEN_GARDEN_ROOM_STUDY.md)。

## 暖色气球挑战

房间里最多放置24个红、橙、金黄、珊瑚色和暖粉色气球，分散在近处与远处，缓慢上下漂浮。目标和完整漂浮范围必须有真实扫描覆盖、家具净空及可见的进场路线；小房间按实际空间减少数量。气球为虚拟目标，不增加物理障碍。

只有实际飞行的机头扫过气球才扎破，出现16片暖色彩纸和来自气球位置的爆破声，飞机继续自然飞行。单目标只计一次；手持和携带不计分。同一轮每颗依次加10、20、30、40、50、60分，此后每颗60分；接住再投保留分数。每10分在最终结算时换1金币，与路程、反弹和穿环奖励合并，推动现有飞机自动成长。当前和结算成绩使用同一个HUD，得分纪录本机保存。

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

调试服务不改变游戏窗口，Release不包含该服务。当前候选60/60反馈、轨迹与握持专项通过，完整套件期望299项；本轮未宣称完整套件通过。专项覆盖气球稳定、原地补回、白色粒子关闭、爆破/穿环空间音、真实反弹奖励和瞄准辅助，输入为合成手部关节，使用真实SDK/房间。玩家存档保持。当前包为`artifacts/competition-demo/spatial-paperplane-trajectory-release-1.0.apk`；完整记录见验证报告。

当前专项候选的本地交付校验（APK、源码、60项反馈、轨迹与握持检查、独立构建、Release和审计）：

```bash
python3 quality/selftest/validate_room_challenges.py --candidate ricochet \
  --debug artifacts/competition-demo/spatial-paperplane-feedback-debug-1.0.apk \
  --release artifacts/competition-demo/spatial-paperplane-trajectory-release-1.0.apk
```

该命令要求当前60项专项结果与Release验收，已经通过；`--static-only`仅校验构建材料。公开仓库只包含脱敏摘要，完整校验需要本地原始产物。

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

金环使用具有平滑法线的金属圆管和PBR材质，保持当前MR环境光照，平时不自发光。优先在距头部2.4米以上的已扫描净空选点；穿过时出现两层白金冲击波、36束金色光芒与空间成功音，约1.05秒后清理，不改变飞机运动。

## 连续路线、家具挑战与接力

有合格净空时，3–7颗暖色气球沿已测得的飞行净空串向远处金环，小箭头指示方向，一投完成串线额外奖励4金币。真实家具反弹后继续扎球或穿环：只有实际机头碰撞才触发，之后扎气球额外6金币，穿环则提升为10金币；同轮最高10，最后统一结算。

飞机预计飞向手边时会亮起接力光圈并发出短空间提示音，提示在飞机飞过后消失。必须进入8厘米范围、主动捏合3个不同帧并稳定40毫秒才接住，待机抓取仍需70毫秒；提示没有碰撞体、不增加动力，也不会自动抓取。更多直接在原HUD展开，正常房间就绪时不显示标定按钮。

气球在完成真实房间快照后出现，抓取前也保持稳定；每次飞机重生保留原位置，已扎破目标原地补回。飞机位置短暂缺少覆盖只暂停操作，不清空仍有效的房间目标。真实房间重新读取或金环换位时才重新放置。气球爆破不使用实心碰撞闪光；飞机默认主/子粒子图像均隐藏，尾迹由实际运动的细线组成。

抓住飞机时显示前三秒的滑翔曲线，依据当前姿态和真实房间预测家具接触、耗能反弹、气球与穿环。静止时标注“参考”，甩手时采用近期实测速度；松手后隐藏，实际飞机仍按真实投掷速度自然飞行。握持点靠近机身中部，抑制微抖和过陡俯仰，平移仍即时跟手。预览使用真实GlideMotion积分和机头扫掠，按反弹段分色；三秒预览并非完整飞行距离承诺，反弹随机变化会使实际后续路径有差异。真实家具没有额外视觉标记；发生实际机头反弹后扎球额外6金币，穿环提升为10，同轮最高10，最终统一结算。

握持贴合：闭合手指时，飞机接触点直接跟随当前拇指与食指中点，重新收紧不会继续沿用抓起瞬间的掌心偏移。开始松手后，最后的接触点随掌心保持，避免开指拉偏；真实速度拟合仍使用独立掌心参考，不把手指伸缩当作甩手加速度。
