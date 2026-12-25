# CarpetGUI Plus

CarpetGUI Plus 是基于 [CarpetGUI v2.1.0](https://github.com/hotpad100c/carpetgui)（作者 hotpad100c，MIT 许可证）二次开发的 [Fabric Carpet](https://github.com/gnembon/fabric-carpet) 规则管理 GUI，保留原作者署名与 LICENSE，Plus 新增功能署名 Like。规则管理与假人管理合一、内置中文、多版本分段出包。当前为测试版 **0.1.25-beta.11**（尚未发布正式版 0.1.25），上一正式版为 **v0.1.24**；mod id 为 `carpetguiplus`，可与原版 CarpetGUI 共存。测试版与正式版分开命名：未真机验证完的版本只标 `0.1.25-beta.N`，验完才升正式版并发 Release。

beta.11 由 GitHub Actions 构建（JDK 25，Stonecutter 节点 1.20.1 / 1.21.1 / 1.21.10，产物在 workflow 的 artifact 中），不是正式 Release。工程中还保留了 1.16.5–26.4 等多个版本的配置；未列入当前构建节点的版本不代表已完成真机验证。客户端与服务端须装同一版本（假人等功能走自定义网络协议，版本不一致可能无法同步）。

CarpetGUI Plus is an enhanced GUI for managing [Fabric Carpet](https://github.com/gnembon/fabric-carpet) rules, based on [CarpetGUI v2.1.0](https://github.com/hotpad100c/carpetgui) by hotpad100c (MIT license; original attribution and LICENSE retained), with Plus additions by Like. Rules and fake-player management in one GUI, built-in Chinese, segmented multi-version builds. Current build: **0.1.25-beta.11** (test build; last formal release **v0.1.24**, no formal 0.1.25 yet; mod id `carpetguiplus`, can coexist with the original CarpetGUI). Beta jars come from GitHub Actions artifacts (JDK 25; nodes 1.20.1 / 1.21.1 / 1.21.10). Client and server must run the same version.

## 特性 (Features)

- **可视化配置**：浏览、搜索和调整 Carpet 规则，支持分类页签、快速切换和自定义输入；带搜索历史（记住最近搜索词、点选回填、可清空）。
- **假人管理**：单个假人与批量小组分开管理（每组最多 20 个、最多 20 组），按存档记录、上下线；单个与小组都可加备注。批量召唤弹窗只填数量，名字自动按序生成（如已有 bot1–bot3 则续 bot4、bot5…，不填空缺）。含攻击/使用（一次与持续）、蹲下、跳跃、丢弃、交换主副手、停止全部等动作按钮，以及原版式背包操作（左/右键取放、拖拽分配、Shift 点击与 Shift 滑动批量转移）。
- **护理开关与自动上线（beta.11）**：每个假人可单独开三个大白话开关（界面悬停有说明）：自动补货（手里方块少于 8 个时从背包补满一整组）、工具防损坏（工具耐久只剩不到 10 点时收回背包、不让它用坏）、自动换工具（手里工具用坏或没了时从背包换一把同类的）；另有进存档自动上线开关。默认全关，服务端权威，单人可用、局域网仅房主可改。批量召唤走队列分批进游戏（每约 250ms 一个），小组与单个假人都可一键停止全部动作。
- **Mod Menu 入口（可选）**：装了 Mod Menu 时可在模组列表点配置按钮打开本界面；没装不影响使用。
- **中文（内置）**：只用内置中文翻译，机器翻译已移除；Carpet 语言与 `commandPlayer` 规则仅在首次运行时默认一次（中文 / 开启），之后尊重手动设置，不再强改。
- **最近修改与修改反馈**：记录最近修改的规则，并在界面和动作栏给出修改提示。
- **规则导出与历史导出**：把已修改规则导出为规则组文件，也可把规则记录导出为可重放的命令清单。
- **完整规则记录**：只追加（append-only）的历史，旧记录不删除；可点选/勾选目标回退，回退本身也追加为新记录。
- **规则集管理 (Rule Stack & Prefab)**：保存、应用和管理多组规则预设，方便在不同场景下快速切换。
- **Acrylic 毛玻璃界面**：Windows 风格亚克力，面板约 80% 透明、无可见边框（靠填充对比分隔），细而淡的滚动条；固定小窗，无设置齿轮、无全屏切换；自适应宽度。

## 依赖 (Dependencies)

- [Fabric Loader](https://fabricmc.net/) 0.18.4
- 与目标 Minecraft 版本对应的 [Fabric API](https://modrinth.com/mod/fabric-api)
- 与目标 Minecraft 版本对应的 [Fabric Carpet](https://modrinth.com/mod/carpet)

> 注：本模组**不需要**另外安装 owo-lib；UI 组件体系参考并移植了 owo-lib 的架构思路，致谢见下文。

## 维护文档

- 项目状态、需求池与已知问题：[PROJECT.md](PROJECT.md)
- 工具链、版本矩阵与发版流程：[MAINTENANCE.md](MAINTENANCE.md)
- 版本变更记录：[CHANGELOG.md](CHANGELOG.md)


## 开源许可与致谢 (License & Acknowledgements)

CarpetGUI Plus 基于 [CarpetGUI v2.1.0](https://github.com/hotpad100c/carpetgui)（作者 hotpad100c）二次开发，采用 [MIT 许可证](LICENSE) 开源，保留原作者署名与 LICENSE。Plus 新增功能（假人管理、批量小组、中文、护理开关、自动上线、队列召唤等）为独立实现；部分功能思路受社区同类项目启发，感谢社区分享。

### owo-lib 致谢 (Third-Party Notice)
本模组内置的 UI 组件体系在设计与实现上参考及移植了 [owo-lib](https://github.com/wisp-forest/owo-lib) 的架构思路。owo-lib 遵循 MIT 开源许可证：

```text
MIT License

Copyright (c) 2021-2024 glisco03, Wisp Forest

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
