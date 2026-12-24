# CarpetGUI Plus 0.1.24

- 基于 CarpetGUI 2.1.0 二次开发，署名 Like；mod id 改为 `carpetguiplus`，可与原版 CarpetGUI 共存。
- 当前发布构建为 Minecraft 1.20.1 与 1.21.10 两个 jar；工程保留多版本配置，当前 Stonecutter 注册节点为 1.20.1、1.21.1、1.21.10。
- 中文翻译兜底：内置中文翻译包，并提供机翻级联补全缺失翻译。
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
