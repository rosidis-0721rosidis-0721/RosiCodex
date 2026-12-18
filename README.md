# RosiCodex

**为 Minecraft 服务器编写一部由玩家亲自解锁的探索手册。**

**Build a field guide that players unlock as they explore your Minecraft server.**

v0.3.0 · Minecraft Java Edition **1.21.11** · Java **21** · Paper / Folia · [MIT](LICENSE)

**主要制作人 / Main creators**  Rosidis/罗西迪斯 · ChatGPT（AI 协作开发 / AI-assisted development）

[下载 JAR / Download](https://github.com/rosidis-0721rosidis-0721/RosiCodex/releases/tag/v0.3.0) · [安装 / Install](#install) · [手动配置 / Configuration](#config) · [联动 / Integration](#link) · [排查 / Troubleshooting](#checks)

## 初衷与首次公开发布 / Motivation and first public release

一座建筑从哪里来、为何在这里、里面有什么，往往只有建造者最清楚。RosiCodex 让管理员把这些知识写成游戏内的书页。玩家可以先读到线索，亲自到访后看到物资记录，击败首领后再读隐藏故事。

Builders know where their structures belong, why they exist and what lies inside. RosiCodex lets administrators turn that knowledge into in-game books. Players can read clues, visit a site to reveal its loot notes and defeat a boss to unlock a hidden story.

| 0.3.0 功能 | Features in 0.3.0 |
|---|---|
| 提供主世界、末地、地狱、特殊四个板块。空目录显示“暂无”。 | The journal has Overworld, End, Nether and Special sections. Empty sections display “暂无” (no entries). |
| 使用原版菜单与可翻页的成书。记录首次发现时间、个人击败次数和收集进度。 | Vanilla menus and books track first visits, personal victories and collection progress. |
| 支持本地自动同步、手写条目优先、可选的材料付费定位和组合首领计数。 | Local automatic imports, manual overrides, optional item-based location fees and group boss tracking are included. |
| 公开版从空目录开始，不含成品图鉴、剧情、建筑、坐标或玩家记录。 | The public build starts empty. It ships without catalog entries, stories, structures, coordinates or player records. |

<a id="install"></a>

## 安装与使用 / Installation and use

1. 使用 Java 21 和 Minecraft Java 1.21.11。面向 Paper、Folia 及其兼容分支。备份后停服，把 `RosiCodex-0.3.0.jar` 放入 `plugins/`。插件可以独立运行，无需额外资源包或 CraftEngine。  
   Use Java 21 and Minecraft Java Edition 1.21.11. This build targets Paper, Folia and compatible forks. Back up and stop the server, then place `RosiCodex-0.3.0.jar` in `plugins/`. Standalone use requires no resource pack or CraftEngine installation.
2. 完整启动，在控制台执行 `rosicodex status`。独立安装时看到零条目是正常的。配置文件为 `plugins/RosiCodex/catalog.yml`。  
   Start the server and run `rosicodex status` in the console. A fresh standalone installation should report zero entries. The configuration file is `plugins/RosiCodex/catalog.yml`.
3. 游戏内输入 `/codex`。左键选择板块和标签，点击图标阅读成书。书页底部返回原目录。当前菜单与系统提示以中文为主，条目支持 UTF-8。  
   Run `/codex` in game. Left-click a section, choose a tab and click an icon to read a book. The link at the bottom of each page returns to the previous list. Menus and system messages are primarily in Chinese. Entry text supports UTF-8.

| 指令 / Command | 中文 | English |
|---|---|---|
| `/codex` · `/rosicodex` · `/rcodex` | 打开四大板块 | Open the four sections |
| `/codex places` · `/codex boss` | 遗迹志与首领志 | Browse structures and bosses |
| `/codex stats` · `/codex locate` | 我的旅程与寻迹 | View progress or look up recorded sites |
| `/codex boss end` | 直接打开末地首领页。板块名可用 `overworld`、`end`、`nether`、`special` | Open the End boss list directly. Valid section names are `overworld`, `end`, `nether` and `special` |
| `/codex ids` | 游戏内管理员查看条目 ID | List entry IDs in game as an administrator |
| `/codex mark <id> <radius>` | 在脚下登记已存在的建筑，半径 1 至 64 格，范围为立方体 | Register an existing site centered on your position, with a cubic radius of 1–64 blocks |
| `/codex award <player> <id>` | 为在线玩家补录发现或增加一次击败 | Record a visit or add one victory for an online player |
| `rosicodex reload` · `rosicodex status` | 控制台重读图鉴或检查状态 | Reload the journal or check status in the console |

管理指令需要 OP 或 `rosicodex.admin`。玩家指令不需要管理权限。登记位置可能被用于付费定位，避免登记私人基地。

Administration requires operator access or `rosicodex.admin`. Browsing requires no administrative permission. Registered sites may become available through paid lookup. Avoid registering private locations.

<a id="config"></a>

## 手动配置 / Manual configuration

保留顶层 `title`、`auto-sync` 和 `cooldown`。将空的 `structures` 和 `bosses` 替换为下列字段结构，使用自己的值。没有首领时保留 `bosses: {}`。以下内容仅作字段说明，尖括号内是占位符。

Keep the top-level `title`, `auto-sync` and `cooldown` settings. Replace the empty `structures` and `bosses` maps using this schema and your own values. Leave `bosses: {}` if you have no bosses. Angle brackets indicate placeholders.

```yaml
structures:
  <entry_id>:
    name: "<display name>"
    icon: MAP
    section: overworld
    keys: ["<namespace>:<structure_id>"]
    chests: []
    where: "<location hints>"
    rules: "<generation rules>"
    story: "<public story>"
    loot: "<visit reward notes>"
    secret: "<optional hidden page>"
    price: {}
bosses:
  <boss_id>:
    name: "<display name>"
    icon: BOOK
    parent: "<entry_id>"
    detect: "encounter:<profile_id>"
    rules: "<combat details>"
    story: "<public story>"
    secret: "<victory story>"
```

- **标识与归类 / IDs and sections**  
  ID 使用 1 至 48 个小写字母、数字或下划线，名称最多 24 个字符。保留已有 ID 可延续进度。首领通过 `parent` 继承建筑的板块。跨维度建筑使用 `section: special` 和 `dimensions: [overworld, end]`。未指定维度的特殊条目可匹配任何维度，仍按世界 UUID 隔离坐标。  
  IDs accept 1–48 lowercase letters, digits or underscores. Names are limited to 24 characters. Keep IDs stable to preserve progress. Bosses inherit their parent’s section. For a multi-dimensional site, use `section: special` and `dimensions: [overworld, end]`. Special entries without a dimension restriction can match any dimension. Coordinates remain isolated by world UUID.
- **识别与解锁 / Detection and unlocks**  
  `keys` 填已注册的结构 ID。手工建筑可用 `keys: []` 并执行 `/codex mark`。`chests` 可填专属箱子战利品表 ID。在生存或冒险模式进入已登记的范围并停留约一秒即可记录到访。购买坐标不会解锁条目。  
  Set `keys` to registered structure IDs. For hand-built sites, use `keys: []` and `/codex mark`. Optional `chests` values are dedicated chest loot table IDs. Spend about a second in the registered area in Survival or Adventure mode to record a visit. Buying coordinates does not count as a visit.
- **击败记录 / Victory credit**  
  独立模式使用 `detect: "tag:<scoreboard_tag>"` 或 `detect: "loot:<namespace>:<path>"`。近战或可追溯到玩家的投射物完成最后一击时记功。多成员首领可设置 `members` 为 2 至 24，提供相同的字符串 UUID `rosicodex:group` 和各不相同的整数 `rosicodex:slot`，编号从 0 开始。只有整组最后一个成员的终结者获得一次记录。  
  Standalone detectors support `detect: "tag:<scoreboard_tag>"` and `detect: "loot:<namespace>:<path>"`. Credit goes to the player landing the final direct or attributable projectile hit. For groups, set `members` to 2–24. Supply a shared UUID string in `rosicodex:group` and unique zero-based integer values in `rosicodex:slot` in each entity’s persistent data. Only the player who finishes the last member receives credit.
- **定位 / Lookup**  
  `price: {}` 关闭收费定位。启用时用原版材料名和数量，例如 `price: {DIAMOND: 4}`。先查当前世界中已记录的最近地点，再由玩家确认。报价 30 秒有效，成交后按 `cooldown` 秒冷却。只扣主背包和快捷栏里的普通材料。位置仅供导航，可能已被探索或拆除。不会传送玩家，也不保证有剩余物资。  
  `price: {}` disables paid lookup. To enable it, use vanilla material names and counts such as `price: {DIAMOND: 4}`. The nearest recorded location in the current world is selected before confirmation. Quotes expire after 30 seconds. A successful purchase starts the `cooldown` in seconds. Only plain items in inventory storage and the hotbar are charged. Coordinates are for navigation. The destination may have been explored or removed. Lookup does not teleport players or guarantee loot.

<a id="link"></a>

## 与 RosiStructGPT 联动 / Connecting RosiStructGPT

1. 安装 [RosiStructGPT 1.6.0](https://github.com/rosidis-0721rosidis-0721/RosiStructGPT/releases/tag/v1.6.0)，保留 `auto-sync: true`，使用 `plugins/rosidis/buildings/` 或 `plugins/rosidis/packs/` 添加自己的内容。完整重启后，RosiCodex 在本服内存中导入条目，不改写 `catalog.yml`。  
   Install [RosiStructGPT 1.6.0](https://github.com/rosidis-0721rosidis-0721/RosiStructGPT/releases/tag/v1.6.0), leave `auto-sync: true` enabled and add your own content to `plugins/rosidis/buildings/` or `plugins/rosidis/packs/`. After a full restart, RosiCodex imports entries locally in memory and leaves `catalog.yml` untouched.
2. 每个启用的住宅和模块中的每个结构定义各生成一条基础资料。仅有模板池或 NBT 文件不会新增条目。住宅可在 `building.yml` 设 `codex: false`。未知群系规则默认归入“特殊”，管理员可手动调整。条目不会自动获得价格、剧情或首领。  
   Each enabled house and each module structure definition produces a basic entry. Template pools and NBT files alone do not create entries. Set `codex: false` in a house’s `building.yml` to exclude it. Unknown biome rules use Special until overridden. Prices, stories and bosses are not invented automatically.
3. 使用 `/codex ids` 获取自动 ID，手写条目时保留它和原识别键。相同 ID、结构键或专属箱子战利品表的手写条目优先。为手写父条目添加首领时使用 `detect: "encounter:<profile_id>"`，其中模板 ID 来自 `plugins/rosidis/encounters.yml`。  
   Use `/codex ids` to find the generated ID. Keep that ID and its detection keys when writing a manual override. Manual entries take priority on matching IDs, structure keys or chest loot tables. To link a boss to a manually defined parent, use `detect: "encounter:<profile_id>"` with a profile from `plugins/rosidis/encounters.yml`.
4. 在控制台检查 `rosistructgpt` 和 `rosicodex status`。修改图鉴后可重读图鉴。修改生成模板或结构定义需完整重启。未连接时可独立使用手写目录。  
   Check `rosistructgpt` and `rosicodex status` in the console. Reload the journal after editing its configuration. Changes to generation templates or structure definitions require a full restart. Manual entries work without the integration.

<a id="checks"></a>

## 维护与构建 / Maintenance and build

- 备份 `plugins/RosiCodex/data/`。`progress.properties` 保存个人记录和冷却，`locations.txt` 保存位置。请勿将这些文件提交到公开仓库。  
  Back up `plugins/RosiCodex/data/`. Personal progress and cooldowns live in `progress.properties`, and coordinates in `locations.txt`. Keep both out of public repositories.
- 若位置为空，确认当前维度、世界、结构 ID 和已经加载的区块。旧玩家的历史战绩无法从世界存档推算。  
  If lookup returns no results, check the dimension, world, structure ID and loaded chunks. Past personal victories cannot be reconstructed from a world save.
- 以 JDK 21 和 Maven 在项目根目录执行 `mvn clean verify`。产物为 `target/RosiCodex-0.3.0.jar`。本版完成了离线测试，具体服务端分支仍需实测。  
  With JDK 21 and Maven, run `mvn clean verify` at the repository root. The output is `target/RosiCodex-0.3.0.jar`. This release has been tested offline. Verify it on your particular server build.
