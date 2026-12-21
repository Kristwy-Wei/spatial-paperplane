# 当前本地发布材料核验

当前反弹候选 Debug/Release 已构建，源码 A11Y 审计通过；原指定真机断开，144 项短回归和 Release 实机验收仍待完成。用户要求本轮暂不运行 30 分钟长稳，上一版的长稳不覆盖新增反弹。

GitHub 仓库为 https://github.com/Kristwy-Wei/spatial-paperplane ，草稿 PR 为 https://github.com/Kristwy-Wei/spatial-paperplane/pull/1 。上一版公开源码 Commit ID 为 `240cd3e384ed347766288163111ee4a7c307e5fe`，上一版 43 项构建输入已回读验证；当前候选有 46 项构建输入，实机仍待验证；本地 vibelab.yaml 已填写实际仓库地址、public 可见性与现有图标转换出的 JPEG。

| 文件 | 用途 | 格式与尺寸 |
| --- | --- | --- |
| assets/icon.jpg | 现有应用图标的发布输入 | JPEG，1024×1024，小于 4 MB |
| assets/landscape.jpg | 真实房间与投掷主题海报 | JPEG，2560×1440，小于 5 MB |
| assets/detail-1.jpg | 三步投掷说明图 | JPEG，2560×1440，小于 5 MB |
| assets/detail-2.jpg | 七级单次挑战路线说明图 | JPEG，2560×1440，小于 5 MB |
| assets/detail-3.jpg | 当前 Release 原生商店真机画面 | JPEG，2560×1440，小于 5 MB |
| assets/detail-4.jpg | 当前生产界面相同的真实房间/HUD截图 | JPEG，2560×1440，小于 5 MB |
| assets/square-poster.jpg | 方形海报 | JPEG，1024×1024，小于 5 MB |

当前七张图片仍是上一版素材，新增反弹和真实落点需使用同版本实录刷新。四张详情图字节互不重复。说明图与真机截图分别标注；展示副本中的旁人面部已模糊处理。真机截图存在头显放置视角，不当作真人手势视频。源文件、尺寸与哈希在本地 artifacts/competition-demo/room-challenges-image-validation.json。

[三分钟离线路演](pitch/rehearsal.html) 包含章节、讲稿、计时和验收状态；[HUD 八状态预览](pitch/hud-preview.html) 有自动区域索引。两次工程录屏得到空文件，当前没有有效视频，不将截图拼接成实玩录屏。

系统 Scene Capture 存档公开绑定、真人投掷舒适度、空间听感、物理走动对齐和完整 Release 真人长稳仍待验收。用户已确认补交许可，截止为 12 月 21 日晚上；VibeLab 云端草稿与正式送审未执行，协议确认与联系电话等仍未齐备。
