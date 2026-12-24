# CarpetGUI Plus

CarpetGUI Plus 是基于 CarpetGUI 2.1.0 二次开发的 [Fabric Carpet](https://github.com/gnembon/fabric-carpet) 规则管理 GUI，署名 Like。当前版本为 **v0.1.24**，mod id 为 `carpetguiplus`，可与原版 CarpetGUI 共存。

当前发布构建为 Minecraft **1.20.1** 与 **1.21.10** 两个 jar。工程中还保留了 1.16.5–26.4 等多个版本的配置，`settings.gradle.kts` 当前注册 1.20.1、1.21.1、1.21.10 三个 Stonecutter 节点；未列入当前发布构建的版本不代表已完成真机验证。

CarpetGUI Plus is an enhanced GUI for managing [Fabric Carpet](https://github.com/gnembon/fabric-carpet) rules, forked from CarpetGUI 2.1.0 by Like. Current version: **v0.1.24** (mod id `carpetguiplus`, can coexist with the original CarpetGUI). Current release builds target Minecraft **1.20.1** and **1.21.10**, with Chinese translations, auto machine-translation fallback, rule/history export, selective rollback, and search history.

## 特性 (Features)

- **可视化配置**：浏览、搜索和调整 Carpet 规则，支持分类页签、快速切换和自定义输入。
- **中文翻译兜底**：内置中文翻译包，并提供机翻级联补全缺失翻译。
- **最近修改与修改反馈**：记录最近修改的规则，并在界面和动作栏给出修改提示。
- **规则导出与历史导出**：把已修改规则导出为规则组文件，也可把规则栈历史导出为可重放的命令清单。
- **勾选式批量回退**：在规则记录中勾选多项后批量回退。
- **规则集管理 (Rule Stack & Prefab)**：保存、应用和管理多组规则预设，方便在不同场景下快速切换。
- **半透明主题与自适应布局**：提供半透明界面主题，并持续优化不同窗口尺寸下的布局表现。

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

CarpetGUI Plus 基于 CarpetGUI 2.1.0 二次开发，采用 [MIT 许可证](LICENSE) 开源。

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
