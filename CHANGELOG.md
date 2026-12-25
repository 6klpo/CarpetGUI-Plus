# CarpetGUI Plus 0.1.25-beta.11（测试版，未发正式版）

> 上一正式版为 v0.1.24；0.1.25 尚未正式发布。客户端与服务端须装同一版本（自定义网络协议，beta.11 协议有变更，勿与旧 beta 混连）。

- **护理三开关**（每个假人单独设置，默认关，服务端权威）：自动补货（手持方块低于 8 从背包补满）、工具防损坏（耐久低于 10 收回背包）、自动换工具（主手工具损坏/消失从背包换同类）。
- **进存档自动上线**：标记的假人在世界/服务器加载后自动上线（走队列错峰），默认关。
- **批量召唤队列**：召唤改为 FIFO 队列分批进游戏（每约 250ms 一个），多次批量排队不叠加爆发。
- **一键停止全部动作**：单个假人（原有）与每个批量小组各一个按钮。
- **远程召唤**：坐标+视角（预选+手动数值），维度由服务端自动检测下发动态生成预选（含维度模组新增维度），名字可填或自动；服务端校验坐标范围与权限，局域网仅房主。
- **Mod Menu 配置入口**（可选依赖）：模组列表配置按钮打开本界面；没装 Mod Menu 不受影响。
- 署名口径：基于 CarpetGUI v2.1.0（作者 hotpad100c，MIT）二次开发，保留原作者署名与 LICENSE；Plus 新增功能单独列明。

---

# CarpetGUI Plus 0.1.25-beta.10（测试版）

- 搜索框下拉：聚焦为空出搜索历史、打字出匹配规则，方向键+回车选择。

---

# CarpetGUI Plus 0.1.25-beta.9（测试版）

> 上一正式版为 v0.1.24；0.1.25 尚未正式发布。测试版与正式版分开命名（`0.1.25-beta.N`），真机验证完才升正式版并发 Release。beta.9 由 GitHub Actions 构建（JDK 25；节点 1.20.1 / 1.21.1 / 1.21.10；产物为 workflow artifact）。客户端与服务端须装同一版本（自定义网络协议）。

- **假人管理**：单个假人与批量小组分开管理（每组最多 20 个、最多 20 组），按存档记录、上下线；单个与小组都可加备注。批量召唤弹窗只填数量，名字自动按序续号生成（不填空缺）。
- **假人动作与背包**：攻击/使用（一次与持续）、蹲下、跳跃、丢弃、交换主副手、停止全部等动作按钮；原版式背包操作（左/右键取放、拖拽分配、Shift 点击与 Shift 滑动批量转移）。
- **界面**：Windows Acrylic 毛玻璃，面板约 80% 透明、无可见边框，细而淡的滚动条；固定小窗，移除设置齿轮与全屏切换；自适应宽度。
- **翻译与默认**：机器翻译已移除，只用内置中文；Carpet 语言（中文）与 `commandPlayer`（开启）仅首次默认一次，之后尊重手动设置。
- **规则记录**：完整只追加（append-only）历史，旧记录不删除；可点选/勾选回退，回退追加为新记录。含搜索历史（记住最近搜索词、点选回填、可清空）。

---

# CarpetGUI Plus 0.1.24（上一正式版）

- 基于 CarpetGUI 2.1.0 二次开发，署名 Like；mod id 改为 `carpetguiplus`，可与原版 CarpetGUI 共存。
- 当时发布构建为 Minecraft 1.20.1 与 1.21.10 两个 jar；工程保留多版本配置，Stonecutter 注册节点为 1.20.1、1.21.1、1.21.10。
- 当时中文翻译兜底：内置中文翻译包，并提供机翻级联补全缺失翻译（机翻已于 0.1.25-beta 系列移除）。
- 规则管理增强：分类页签、最近修改、修改反馈、规则导出、历史导出与勾选式批量回退。
- 界面增强：半透明主题，并持续优化搜索性能与自适应布局。

---

# 上游 CarpetGUI 2.1.0

### Fixes

* **Lag when searching with many rules** ([#21](https://github.com/hotpad100c/carpetgui/issues/21)): rule rows are now built once and reused. Typing in the search box only updates highlights and re-mounts the matching rows, instead of rebuilding every widget on each keystroke.
* **Enum rule values recorded with changed case** ([#20](https://github.com/hotpad100c/carpetgui/issues/20)): values such as `false` and `FALSE` no longer count as a change, so the rule stack stops recording spurious entries.
* **Hotkey does nothing on some servers** ([#11](https://github.com/hotpad100c/carpetgui/issues/11)): when the server does not have CarpetGUI installed and there is no local cache, the screen is now built from the rules Carpet syncs. If no rules are available at all, an actionbar message explains why the screen cannot open.
* **Crash when joining a server on 1.21.5** ([#5](https://github.com/hotpad100c/carpetgui/issues/5)): added a dedicated 1.21.5 build, since 1.21.5 changed the `CompoundTag` API. The 1.21.4 build is now limited to 1.21.4.
* **Search box shows a caret but ignores typing** ([#22](https://github.com/hotpad100c/carpetgui/issues/22)): the search box now gets real keyboard focus when the rules screen opens, so you can type without clicking it first.
* **Click sound while typing in the search box** ([#23](https://github.com/hotpad100c/carpetgui/issues/23)): typing no longer plays a button click on every character. With an IME, committing several characters at once used to stack the sound.
* **Watchdog crash when quitting after opening the screen** ([#24](https://github.com/hotpad100c/carpetgui/issues/24)): the background thread that saves the rule cache no longer keeps the game process alive, so the game exits normally instead of hanging until the shutdown watchdog kills it.

### Features

* **Configurable menu size and combined filters** ([#7](https://github.com/hotpad100c/carpetgui/issues/7), [#25](https://github.com/hotpad100c/carpetgui/issues/25)):
  * A new settings panel adjusts UI scale (50%–150%), menu width, menu height and category panel width.
  * Hold Shift or Ctrl while clicking categories to combine several filters, for example *modified* + a category. Only rules that match every selected filter are shown.
