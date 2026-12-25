# CarpetGUI Plus 维护手册

> 交接目标：新维护者按本文档可完成日常巡检、版本适配与发版。
> 配套看板：[PROJECT.md](PROJECT.md)。
> 当前版本：CarpetGUI Plus 0.1.25-beta.11 测试版（mod id: `carpetguiplus`，署名 Like）；上一正式版 v0.1.24，0.1.25 尚未正式发布。beta 由 GitHub Actions 构建（JDK 25，节点 1.20.1/1.21.1/1.21.10，artifact 取 jar）。客户端与服务端须装同一版本（自定义网络协议）。

## 0. 署名与可选依赖

- 基于 CarpetGUI v2.1.0（作者 hotpad100c，MIT 许可证，原仓库 https://github.com/hotpad100c/carpetgui）二次开发；保留原作者署名与 LICENSE 文件，Plus 新增功能单独列明。借鉴社区同类项目思路的功能均为自行实现，不复制他人代码。
- Mod Menu 为可选依赖（compile-only，不打包、不强制）：节点版本在 versions/<mc>/gradle.properties 的 deps.modmenu_version（1.20.1=7.2.2、1.21.1=11.0.5、1.21.10=16.0.1），入口类 compat/ModMenuCompat，没装 Mod Menu 时不会被加载。

## 1. 工具链（精确版本，升级前先记录旧值）

| 组件 | 版本 | 位置/来源 |
|---|---|---|
| JDK（构建用） | 25 | 维护者本机安装路径 |
| JDK（系统备用） | 21 | 维护者本机安装路径 |
| Gradle | 9.8.2 | 项目外部准备好的 Gradle；不依赖项目内 wrapper |
| Stonecutter 插件 | 0.7.10 | settings.gradle.kts |
| Fabric Loom 插件 | 1.19.7（remap 变体） | stonecutter.gradle.kts |
| Fabric Loader | 0.18.4 | gradle.properties `deps.fabric_loader` |

> Loom 1.19.7 要求 JVM ≥ 25。系统 JDK 21 只能配 Loom ≤ 1.10.x，不要混用。具体路径以维护者本机环境为准，不要把某台机器的绝对路径写死进文档。

## 2. 当前启用构建矩阵

`settings.gradle.kts` 中 Stonecutter 当前注册三版（1.20.1 / 1.21.1 / 1.21.10，`vcsVersion = "1.21.1"`；其余版本配置保留在 versions/）。beta.11 三节点全构建（上一正式版 v0.1.24 只发了 1.20.1 与 1.21.10）：

- **1.20.1**（mc >=1.20 <=1.20.2，fabric-api 0.92.7+1.20.1，carpet 1.20-1.4.112）
- **1.21.10**（mc >=1.21.9 <=1.21.10，fabric-api 0.134.0+1.21.9，carpet 1.21.9-1.4.185+v250930）
- **1.21.1**（mc >=1.21 <=1.21.3，fabric-api 0.116.9+1.21.1，carpet 1.21-1.4.147）

其余 15 个版本的 `versions/<mc>/gradle.properties` 全部保留未删。
恢复方法见第 5 节。

### 分段合并发布（2026-12-24 已定方案）

不追求「一个大版本一个 jar」：小版本间存在 API 断点（如 1.21.5 数据标签、1.21.9 输入事件/开屏方法），硬兼容易在游戏内崩溃。改为按 API 断点分段，每段只出一个 jar，`mc_dep` 声明覆盖该段全部小版本：

| 系列 | 分段 jar |
|---|---|
| 1.20.x | 1.20~1.20.2 / 1.20.3~1.20.6 |
| 1.21.x | 1.21~1.21.3 / 1.21.4~1.21.8 / 1.21.9~1.21.11 |
| 26.x | 26.1~26.2 / 26.3~26.4 |
| 1.16.5~1.19.4 | 旧版按现状保留 |

红线：每段必须逐小版本真机验证（至少段首+段尾，跑冒烟清单）后，才能扩大 `mc_dep` 声明范围；禁止只改声明不验证就发布。1.20.1 包与 1.21.10 包已是分段形态；1.21.11 待验证后并入 1.21.9~1.21.11 段。beta.11 不扩大声明。

## 3. 依赖版本对应表（18 个构建节点，来自 versions/*/gradle.properties）

| MC 版本 | Fabric API | Carpet | mc_dep |
|---|---|---|---|
| 1.16.5 | 0.42.0+1.16 | 1.16.5-1.4.44+v210714 | >=1.16 <=1.16.5 |
| 1.17.1 | 0.46.1+1.17 | 1.17.1-1.4.57+v220119 | >=1.17 <=1.17.1 |
| 1.18.2 | 0.77.0+1.18.2 | 1.18.2-1.4.69+v220331 | >=1.18 <=1.18.2 |
| 1.19.4 | 0.87.2+1.19.4 | 1.19.4-1.4.101+v230319 | >=1.19 <=1.19.4 |
| 1.20.1 | 0.92.7+1.20.1 | 1.20-1.4.112+v230608 | >=1.20 <=1.20.2 |
| 1.20.3 | 0.91.1+1.20.3 | 1.20.3-1.4.128+v231205 | >=1.20.3 <=1.20.4 |
| 1.20.5 | 0.97.7+1.20.6 | 1.20.5-1.4.140+v240423 | >=1.20.5 <=1.20.6 |
| 1.21.1 | 0.116.9+1.21.1 | 1.21-1.4.147+v240613 | >=1.21 <=1.21.3 |
| 1.21.4 | 0.119.2+1.21.4 | 1.21.4-1.4.161+v241203 | =1.21.4 |
| 1.21.5 | 0.128.2+1.21.5 | 1.21.5-1.4.169+v250325 | =1.21.5 |
| 1.21.6 | 0.128.2+1.21.6 | 1.21.6-1.4.176+v250617 | >=1.21.6 <=1.21.8 |
| 1.21.9 | 0.134.0+1.21.9 | 1.21.9-1.4.185+v250930 | >=1.21.9 <=1.21.10 |
| 1.21.10 | 0.134.0+1.21.9（复用 1.21.9 系） | 1.21.9-1.4.185+v250930（同上） | >=1.21.9 <=1.21.10 |
| 1.21.11 | 0.141.1+1.21.11 | 1.21.11-1.4.193+v251211 | =1.21.11 |
| 26.1 | 0.145.3+26.1.1 | 26.1+v260401 | ^26.1- |
| 26.2 | 0.161.0+26.2 | 26.2+v260616 | ^26.2 |
| 26.3 | 0.161.0+26.3 | 26.3 | ^26.3 |
| 26.4 | 0.169.4+26.4 | 26.4+v261209 | ^26.4 |

注意：26.1–26.4 走独立构建脚本 `unobfuscated.gradle.kts`，不是 `build.gradle.kts`。

## 4. 日常构建

主路线 GitHub Actions（`.github/workflows/build.yml`）：推 `main` 或手动触发，JDK 25（temurin）+ Gradle 9.8.2，构建三节点，产物上传为 artifact `CarpetGUI-Plus-jars`：

```text
gradle :1.20.1:build :1.21.1:build :1.21.10:build --stacktrace
```

本地备选：项目外部准备好的 JDK 25 与 Gradle 9.8.2，在仓库根目录跑同一组目标。

- 产物：`versions/<mc>/build/libs/carpetguiplus-<版本>+<mc>.jar`（`-sources.jar` 是源码包）；Actions artifact 路径 `versions/*/build/libs/*.jar`
- 发布物 = 不带 `-sources`/`-dev` 后缀的 jar；beta 只取 artifact，不发 Release
- **首次构建/加新版本会慢**：Loom 要本地重映射 Minecraft/Fabric/Carpet 源码（CPU 密集，不走镜像）。之后有缓存，单版本 ~1–2 分钟。
- Maven 镜像已配（阿里云 public/gradle-plugin），官方仓库兜底。

### 构建排障速查

| 症状 | 处理 |
|---|---|
| `dpkg was interrupted` / apt 装包失败 | `mkdir -p /usr/share/man/man1 && dpkg --configure -a` |
| Gradle `Could not parse daemon handshake` | 分发包解压不完整，重新解压到干净目录 |
| `fabric-loom requires JVM 25` | 把 JAVA_HOME 指向本机 JDK 25 安装目录 |
| 残留 daemon 吃内存 | `pkill -9 -f GradleDaemon` |
| implicit dependency 报错（stonecutterGenerate） | 已在 build.gradle.kts 显式声明依赖，勿删 `tasks.named<...>("compileJava"/"processResources"/"sourcesJar")` 那三段 |

## 5. 版本适配流程（新增一个 MC 版本）

1. `versions/<新版本>/gradle.properties`：写 `deps.fabric_api`、`deps.carpet_version`、`mod.mc_title`、`mod.mc_dep`（对照第 3 节格式；Fabric API/Carpet 版本查 maven.fabricmc.net 与 masa.dy.fi/maven）
2. `settings.gradle.kts`：把版本号加进 `versions(...)`；26.1+ 的版本走 `.buildscript("unobfuscated.gradle.kts")`
3. 编译报 `cannot find symbol` → 看 stonecutter.gradle.kts 的 `replacements` 块：按版本区间加 `string(eval(current.version, ">=x")) { replace(旧API, 新API) }`
4. access widener：≥1.21.6 用 `carpetgui-1.21.6.accesswidener`（build.gradle.kts 里选择逻辑）
5. 跑 `:<版本>:build` 验证；产物进 `versions/<版本>/build/libs/`

## 6. 发版流程

命名：测试版 `0.1.25-beta.N` 与正式版分开；未真机验证完不得升正式版、不得发 Release、不得宣称正式发布。上一正式版 v0.1.24。

1. `gradle.properties` 改 `mod.version`（beta 递增 N；验完才改正式号）
2. 推 `main` 触发 GitHub Actions（或本地同目标构建），确认三节点 `BUILD SUCCESSFUL`，从 artifact 取 jar
3. `unzip -tq` 校验 jar 完整性
4. beta：只发 artifact jar 给测试者，注明客户端与服务端须同版本；正式版：复制到维护者约定的发布目录（文件名 `CarpetGUI-Plus-<版本>+<mc>.jar`）并发 Release
5. 更新 PROJECT.md 看板与 CHANGELOG（及 README/本文档版本口径）
6. 游戏内冒烟（PROJECT.md 清单）：F9 界面/搜索历史 → 改规则与记录回退 → 假人单个/批量/备注/动作/背包 → 导出与规则组

## 7. 周期巡检（B1，进入运营期后执行）

- **每周**：GitHub Actions 三节点构建冒烟（确认工具链没坏）
- **每月**：复盘已知问题清单（PROJECT.md），关闭已验证修复项
- **每季**：依赖评估——查 Fabric API / Carpet 新版本，MC 新版本是否需要适配；评估是否升级 Loom/Gradle
- 指标：构建可用性、已知问题关闭率、依赖更新及时率

## 8. 代码地图（改哪里）

| 需求 | 文件 |
|---|---|
| 规则页（搜索/搜索历史/筛选/导出） | `screen/rulesEditScreen/RulesEditScreen.java`、`RuleWidget.java` |
| 规则组页 | `screen/ruleGroup/RuleGroupScreen.java`、`RuleGroupLoader.java`、`RuleCommand.java` |
| 规则栈/预设/只追加历史 | `ruleStack/`（含 `RuleHistoryEntry.java`）、`screen/ruleStack/` |
| 假人（单个/批量小组/备注/动作/背包） | `fakePlayer/`（上限：20/组、20 组）、`screen/fakePlayer/FakePlayerScreen.java` |
| 持久化 | `settings/CarpetGUIConfigManager.java`（收藏/最近规则/搜索历史；无设置面板/全屏，固定小窗） |
| 默认一次（中文/commandPlayer）与内置中文 | `CarpetGUI.java`（marker 文件防重复强改；机器翻译已移除） |
| 客户端-服务端同步 | `network/`（PacketIDs 命名空间 `carpetguiplus`；改协议须客户端与服务端同版本） |
| UI 框架与主题 | `ui/`（Acrylic 约 80% 透明无边框、细淡滚动条在 `ui/theme/UITheme.java`、`ui/container/ScrollContainer.java`） |
| 多版本差异 | 源码内 `//? if <x.y {` 条件注释 + stonecutter.gradle.kts replacements |
| 文案 | `resources/assets/carpetguiplus/lang/{zh_cn,en_us}.json` |

## 9. 红线

- 命名空间一律 `carpetguiplus`，别改回 `carpetgui`（会与原版 CarpetGUI 冲突）
- `MOD_ID = "carpetguiplus"`（CarpetGUI.java）与 fabric.mod.json 的 id 必须一致
- Stonecutter 条件注释 `//?` 是构建期处理的，别在生成目录 `versions/*/build/` 里直接改代码——改 `src/main`
- 26.x 分支的 API 用 `/*...*/` 注释体包旧代码，格式别破坏（stonecutter 靠它切分支）
- beta 与正式版分开命名；未真机验证完不升正式版、不发 Release
- 客户端与服务端同版本；改网络协议/payload 时两端一起改、一起升版
- 语言与 `commandPlayer` 只默认一次，勿改成每次启动强改；机器翻译已移除，勿加回（只用内置中文）
