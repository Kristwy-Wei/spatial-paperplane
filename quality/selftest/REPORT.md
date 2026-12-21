# 当前工程验收

AI Studio 生成模型版在 PB3310PGL7130014B 上完成 **169/169** 短回归，runId1797848062475 / PID27677，complete=true、error=null。三款基础飞机由用户指定的 [AI Studio](https://3d.bytedance.net/generate/agent) 分别生成：经典款240面、滑翔机708面、喷气式234面。平台生成、优化及分件流程9/9完成、三款成功；应用使用已有独立机翼且符合预算的原始生成GLB，保留纸质造型与PBR材质，再统一方向、尺寸和动画分组。[模型来源](landing-challenge/model-provenance.json)。

同一轮检查覆盖实际GLB加载、三种轮廓、左右翼折叠/展开、后续等级增加结构、完整掌心瞄准、累计金币成长、六阶段飞行响应和滑翔差异、实际家具碰撞与最多两次反弹、目标结算、音频和清理。输入是合成手部关节，使用真实SDK及已扫描房间；测试前后玩家存档逐项一致。[脱敏回归摘要](landing-challenge/regression-summary.json)。

Release启动、飞机切换/返回、重启与成长显示通过；项目和运行时审计均0错误，Debug测试入口不进入Release。独立构建Debug401项、Release397项运行内容一致，70项编译输入匹配。[Release摘要](landing-challenge/release-runtime-summary.json)、[独立构建](landing-challenge/clean-build-validation.json)、[交付校验](landing-challenge/engineering-gate.json)。

Debug SHA256：`525a0d425e01f6f66e13c677d05290056bcf9a0ceaaf82a50ba96ac12bb6df8c`。Release SHA256：`a6c060e3f6040bed8ffd31c77deafa1e2a966b7c03269b4c7be319597a4d9d2d`。当前交付文件名`paperplane-evolution-release-1.0.apk`；构建方法见README。

金币成长门槛为40、120、240、400、600，前两次进化机型，之后继续增加可见结构并提升投掷响应和滑翔能力，升级不扣金币。同样合成手部输入下六阶段初速度及无房间障碍的计算路程递增；实际飞行仍受真实家具、扫描缺口和8秒寿命限制。机头相对抓起时掌心到捏合点固定，开指不重定义方向。原生窗口只切换三款飞机。

[六阶段模型结构图](../competition/pitch/evolution-models.png)来自实际SDK局部网格，示意色不代表MR材质或真人观感。本轮未做30分钟长稳，真人手感、空间听感、佩戴走动对齐及连续真人实录未判定；工程自测不保证参赛名次。旧版本和早期失败记录保留在本地，公开仓库不包含房间坐标、录屏、玩家存档或原始设备日志。

本地完整证据可用 `quality/selftest/validate_room_challenges.py --candidate ricochet` 核对；该校验需要本地原始产物，公开仓库仅保留脱敏摘要。
