# 当前工程验收：连续路线、真实反弹挑战与主动接力

当前候选在指定真机上完成 **279/279** 短回归，runId1797861064021 / PID863，complete=true、error=null。合成手部关节用于输入，房间、运动、碰撞和音频使用真实SDK。自测前后当前玩家存档逐项一致。[脱敏回归摘要](balloons/regression-summary.json)。

3–7颗暖色气球在实际净空中串向较远的金属环，小箭头提示进场方向；完整路线加4金币。实际原生飞行已连续扎破完整3颗串线。真实家具标记引导反弹：实际机头碰撞触发挑战，之后扎球加6，穿环提升为10，同轮最高10，最终结算一次。奖励分支由测试回调核对，尚无真人完成整段反弹后穿环的证据。近手接力光圈与空间音实际出现，仍需主动捏合，携带不计分。

普通Release的更多展开、三款选机、恢复原机型、收起、重启与金币/机型保存通过。更多在同一HUD展开；正常房间就绪时隐藏标定按钮。四个运行节点审计0错误、0警告；所有Debug测试入口不进入Release。98项构建输入匹配当前候选，独立构建Debug404项、Release400项运行内容分别一致。[Release摘要](landing-challenge/release-runtime-summary.json)、[运行审计](landing-challenge/runtime-audit-summary.json)、[干净构建](landing-challenge/clean-build-validation.json)、[工程门禁](landing-challenge/engineering-gate.json)。

Debug SHA256：`73aaedb39f157802a237815b3358b8c78ac1f8fdab804e4c06050ad657994d7c`。Release SHA256：`037152ff8db06bdca2bd51e856f4a948034b801c37a6a097aa60de96d9fe7c26`。本地交付文件为`spatial-paperplane-connected-release-1.0.apk`，构建方法见README。

三款基础飞机由指定的[AI Studio](https://3d.bytedance.net/generate/agent)生成，保留原始独立网格、PBR材质和折翼。累计40、120、240、400、600金币自动成长，提升外形、投掷响应和滑翔能力，升级不扣金币。真实飞行继续受家具、扫描缺口及14秒期限限制，没有固定起步速度或空中推进。[模型来源](landing-challenge/model-provenance.json)。

12秒建议性能采样采集成功，Runtime平均89.7FPS；App无有效样本，整体SKIPPED。该结果不代表应用FPS或完整真人飞行/特效性能。[性能摘要](balloons/performance-summary.json)。本轮按用户要求不做30分钟长稳；真人手感、空间听感、佩戴走动对齐和同版本连续实录仍待验收。工程自测不保证参赛名次，正式VibeLab和大赛表单提交未执行。

公开仓库仅包含便携源码与脱敏证据。原始录屏、真实房间数据、玩家存档和设备日志留在本地；完整`validate_room_challenges.py --candidate ricochet`门禁需要本地原始产物。旧版本证据不用于当前候选结论。
