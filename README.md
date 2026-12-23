# RosiCodex

**为 Minecraft 服务器编写一部由玩家亲自解锁的探索手册。**

**Build a field guide that players unlock as they explore your Minecraft server.**

v0.7.0 · Minecraft Java Edition **1.21.11** · Java **21** · Paper / Folia · [MIT](LICENSE)

**主要制作人 / Main creators**  Rosidis/罗西迪斯 · ChatGPT（AI 协作开发 / AI-assisted development）

[历史发行 / Releases](https://github.com/rosidis-0721rosidis-0721/RosiCodex/releases) · [安装 / Install](#install) · [手动配置 / Configuration](#config) · [联动 / Integration](#link) · [排查 / Troubleshooting](#checks)

## 0.7.0 文件迁移 / Storage upgrade

玩家进度、地点索引、史册和缓存分开存放。旧文件来自 `plugins/RosiCodex/`。首次迁移时已有的进度文件或地点索引如果在后续启动时丢失，插件会报错。请停服恢复最近的完整备份。

Player progress, locations, stories and caches have separate paths. The upgrade reads `plugins/RosiCodex/`. If a progress or location file present at migration goes missing later, startup reports it. Restore the most recent complete backup with the server stopped.

| 旧目录内 / Legacy path | 相对于 `plugins/rosidis/public/` / New relative path |
|---|---|
| `catalog.yml` | `config/codex.yml` |
| `data/progress.properties` | `players/codex/progress.properties` |
| `data/locations.txt` | `worlds/locations.txt` |
| `history.yml` | `stories/history.yml` |
| `lost-book.yml` | `stories/lost-book.yml` |
| `history-last-good.yml` | `system/cache/history-last-good.yml` |
| `journal-cache.yml` | `system/cache/journal-cache.yml` |
| `packs/` | `stories/packs/` |

1. 停服并备份插件目录和世界。首次迁移需额外空间存放备份和工作副本。替换 JAR，完整启动。每个插件可独立升级。<br>
   Stop the server and back up plugins and worlds. Allow disk space for both a snapshot and a working copy. Replace the JAR and start the server. Each plugin upgrades independently.
2. 有旧文件时，先按新路径生成 `backups/codex-v1/files/` 和 `SHA256SUMS`。在 `backups/codex-v1/` 下运行 `sha256sum -c SHA256SUMS` 可核对快照。源文件保持原样。<br>
   The first migration snapshots legacy files under their new paths. Run `sha256sum -c SHA256SUMS` in `backups/codex-v1/` to verify that snapshot. Originals stay in place.
3. 符号链接、不同内容的同名文件或校验失败会中止迁移。根据日志检查冲突后重启。保留 `system/migration/codex-v1.done`。完成后只编辑新目录。<br>
   Links, differing files at the same path or failed checks stop migration. Resolve the reported conflict and restart. Keep `system/migration/codex-v1.done`. Edit only the new paths once complete.

首次快照只反映升级时的状态。平时请备份整个 `plugins/rosidis/public/` 和世界。回滚前先保存最新进度，再恢复同一时间点的插件、配置和存档。

The snapshot covers the upgrade only. Back up the entire `plugins/rosidis/public/` tree and worlds regularly. Preserve new progress before restoring a matched set of plugins, data and worlds.

## 0.6.0 更新 / Changes in 0.6.0

| 中文 | English |
|---|---|
| 首页按用途分组，新增教程和最近一次成交回看。旧版没有保存的购买记录无法补回。 | The home screen groups tasks and adds a guide and a receipt for the latest successful purchase. Older sales cannot be reconstructed. |
| 玩家先看材料清单。确认并通过背包预检后才开始查找，复核成功后自动付款。成交前不显示目标的距离、方向或坐标。 | Players review the cost first. Search starts after consent and an inventory check. A verified match triggers payment. Distance, direction and coordinates stay hidden until the sale succeeds. |
| 管理员有独立的只读查询页。扩展可以读取目录、打开付费确认页、订阅成交事件。 | Administrators have a read-only lookup page. Extensions can read the directory, open a confirmation screen and subscribe to purchases. |

本分支为源码版本。用 JDK 21 在项目根目录运行 `mvn clean verify` 构建。默认目录为空。

This branch contains source code. Build it with JDK 21 and `mvn clean verify` at the repository root. The default catalog is empty.

## 0.5.4 更新 / Changes in 0.5.4

- 寻迹优先排除已记录的到访、开箱、首领击败和已售坐标；区块加载与地点登记本身不再等于探索。
- 对目标区块异步读取标准 Anvil 存档，允许新区域和活动时间为零的预生成区块；无法核验时跳过。首次查询无结果也继续有限次数的扩展搜索。
- 报价后付款前再次核验，同一地点只能成交一次；失败不扣材料。旧进度、目录和叙事配置保留。

- Paid lookup excludes recorded visits, opened loot, boss defeats and sold coordinates. Loading a chunk or indexing a site alone does not count as exploration.
- The target's Anvil chunk is checked asynchronously. A new chunk or an existing chunk with zero inhabited time can qualify. Unknown storage evidence is rejected. Bounded follow-up searches also run after an initial miss.
- The target is rechecked before payment; each location can be sold once, and failed searches do not charge. Existing progress, catalogs and narrative configuration are retained.

## 0.5.2 更新 / Changes in 0.5.2

[史册与残篇配置教程 / Chronicle and manuscript guide](HISTORY.md) · 到访解锁、缺文遮挡、校验与热重载，不附带任何剧情。 / Visit-based unlocks, redacted passages, validation and live reload. No bundled lore.

## 0.4.0 更新 / Changes in 0.4.0

| 中文 | English |
|---|---|
| 支持版本化内容包的建筑和首领图鉴。可用旧 ID 关联已有记录，手写字段优先。 | Import structure and boss entries from versioned content packs. Bind them to existing IDs to preserve progress. Manual fields take precedence. |
| 组合到访、击败、发现和解锁条件。新增事件提交、进度查询和首次解锁监听接口。 | Combine visits, victories, discoveries and unlocks. New APIs report events, query progress and notify listeners of first unlocks. |
| 每 20 刻的后台扫描预算默认从 96 降为 8。缓存已扫描区块，保留玩家进入区块时的检查。 | The default background scan budget drops from 96 to 8 per 20 ticks. Scanned chunks are cached. Player entry checks remain active. |

[条件与接口 / Conditions and API](#conditions) · [升级 / Upgrade](#upgrade)

## 项目初衷 / Motivation

一座建筑从哪里来、为何在这里、里面有什么，往往只有建造者最清楚。RosiCodex 让管理员把这些知识写成游戏内的书页。玩家可以先读到线索，亲自到访后看到物资记录，击败首领后再读隐藏故事。

Builders know where their structures belong, why they exist and what lies inside. RosiCodex lets administrators turn that knowledge into in-game books. Players can read clues, visit a site to reveal its loot notes and defeat a boss to unlock a hidden story.

| 0.4.0 功能 | Features in 0.4.0 |
|---|---|
| 提供主世界、末地、地狱、特殊四个板块。空目录显示“暂无”。 | The journal has Overworld, End, Nether and Special sections. Empty sections display “暂无” (no entries). |
| 使用原版菜单与可翻页的成书。记录首次发现时间、个人击败次数和收集进度。 | Vanilla menus and books track first visits, personal victories and collection progress. |
| 支持本地自动同步、手写条目优先、可选的材料付费定位和组合首领计数。 | Local automatic imports, manual overrides, optional item-based location fees and group boss tracking are included. |
| 公开版从空目录开始，不含成品图鉴、剧情、建筑、坐标或玩家记录。 | The public build starts empty. It ships without catalog entries, stories, structures, coordinates or player records. |

<a id="install"></a>

## 安装与使用 / Installation and use

1. 使用 Java 21 和 Minecraft Java 1.21.11。面向 Paper、Folia 及其兼容分支。备份后停服，把 `RosiCodex-0.7.0.jar` 放入 `plugins/`。插件可以独立运行，无需额外资源包或 CraftEngine。<br>
   Use Java 21 and Minecraft Java Edition 1.21.11. This build targets Paper, Folia and compatible forks. Back up and stop the server, then place `RosiCodex-0.7.0.jar` in `plugins/`. Standalone use requires no resource pack or CraftEngine installation.
2. 完整启动，在控制台执行 `rosicodex status`。独立安装时看到零条目是正常的。配置文件为 `plugins/rosidis/public/config/codex.yml`。<br>
   Start the server and run `rosicodex status` in the console. A fresh standalone installation should report zero entries. The configuration file is `plugins/rosidis/public/config/codex.yml`.
3. 游戏内输入 `/codex`。先在首页选择用途，再左键选择板块和标签，点击图标阅读成书。书页底部返回原目录。当前菜单与系统提示以中文为主，条目支持 UTF-8。<br>
   Run `/codex` in game. Pick a task on the home page, choose a section and tab and click an icon to read a book. The link at the bottom of each page returns to the previous list. Menus and system messages are primarily in Chinese. Entry text supports UTF-8.

| 指令 / Command | 中文 | English |
|---|---|---|
| `/codex` · `/rosicodex` · `/rcodex` | 打开首页 | Open the home page |
| `/codex guide` · `/codex help` | 打开使用教程 | Open the in-game guide |
| `/rosilock` | 打开寻迹，支持 `free`、`target` 和管理用 `status` | Lookup shortcut with `free`, `target` and privileged `status` |
| `/codex lock [id]` | 仅显示已定价建筑，指定条目可直接查看费用 | Browse priced structures or open a cost confirmation |
| `/codex target` | 在原世界回看本人最近一笔成交 | Review your latest purchase in its original world |
| `/codex free [id]` | 授权玩家打开查询页或直接查找建筑 | Open the privileged lookup page or query a structure |
| `/codex places` · `/codex boss` | 遗迹志与首领志 | Browse structures and bosses |
| `/codex stats` · `/codex locate` | 我的旅程与寻迹 | View progress or locate structures |
| `/codex boss end` | 直接打开末地首领页。板块名可用 `overworld`、`end`、`nether`、`special` | Open the End boss list directly. Valid section names are `overworld`, `end`, `nether` and `special` |
| `/codex ids` | 管理员在游戏或控制台查看 ID 与绑定 | List IDs and bindings in game or in the console |
| `/codex mark <id> <radius>` | 在脚下登记已存在的建筑，半径 1 至 64 格，范围为立方体 | Register an existing site centered on your position, with a cubic radius of 1–64 blocks |
| `/codex award <player> <id>` | 为在线玩家补录发现或增加一次击败 | Record a visit or add one victory for an online player |
| `rosicodex preview` | 预检图鉴和 ID 绑定 | Validate the candidate journal and preview ID bindings |
| `rosicodex reload` · `rosicodex status` | 控制台重读图鉴或检查状态 | Reload the journal or check status in the console |

`lock` 和 `free` 可传条目 ID、已绑定的 ID、结构键或唯一的建筑名称。重名请用完整 ID。`free` 限 OP、`rosicodex.admin` 或 `rosicodex.lock.free`。仅委托查询时授予最后一个节点即可。查询前和返回结果前都会检查权限。

`lock` and `free` accept an entry ID, a bound ID, a structure key or a unique structure name. Use the full ID for ambiguous names. Access to `free` requires operator status, `rosicodex.admin` or `rosicodex.lock.free`. Grant the last node to delegate lookup alone. Permissions are checked before search and again before delivery.

免费查询比较本世界边界内的登记点与有界原版定位结果，可包含已探索、已售、未定价或已被拆除的旧址。它不写入售出或购买记录，每位玩家间隔 2 秒。原版查询最多 8 个结构键，半径参数上限 32。设置 `locate-radius: 0` 时只用登记点。

Free lookup compares registered sites and bounded native results inside the current world border. It can include visited, sold, unpriced or demolished sites. It writes no sales or receipts and has a separate two-second per-player throttle. Native search uses at most eight keys and caps the radius argument at 32. Set `locate-radius: 0` to use registered sites alone.

其他管理指令需要 OP 或 `rosicodex.admin`。玩家指令不需要管理权限。登记位置可能被用于付费定位，避免登记私人基地。

Other administration commands require operator access or `rosicodex.admin`. Browsing requires no administrative permission. Registered sites may become available through paid lookup. Avoid registering private locations.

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
  旧式 ID 使用 1 至 48 个小写字母、数字或下划线，名称最多 24 个字符。保留已有 ID 可延续进度。首领通过 `parent` 继承建筑的板块。跨维度建筑使用 `section: special` 和 `dimensions: [overworld, end]`。未指定维度的特殊条目可匹配任何维度，仍按世界 UUID 隔离坐标。  
  Legacy IDs accept 1–48 lowercase letters, digits or underscores. Names are limited to 24 characters. Keep IDs stable to preserve progress. Bosses inherit their parent’s section. For a multi-dimensional site, use `section: special` and `dimensions: [overworld, end]`. Special entries without a dimension restriction can match any dimension. Coordinates remain isolated by world UUID.
- **识别与解锁 / Detection and unlocks**  
  `keys` 填已注册的结构 ID。手工建筑可用 `keys: []` 并执行 `/codex mark`。`chests` 可填专属箱子战利品表 ID。在生存或冒险模式进入已登记的范围并停留约一秒即可记录到访。购买坐标不会解锁条目。  
  Set `keys` to registered structure IDs. For hand-built sites, use `keys: []` and `/codex mark`. Optional `chests` values are dedicated chest loot table IDs. Spend about a second in the registered area in Survival or Adventure mode to record a visit. Buying coordinates does not count as a visit.
- **击败记录 / Victory credit**  
  独立模式使用 `detect: "tag:<scoreboard_tag>"` 或 `detect: "loot:<namespace>:<path>"`。近战或可追溯到玩家的投射物完成最后一击时记功。多成员首领可设置 `members` 为 2 至 24，提供相同的字符串 UUID `rosicodex:group` 和各不相同的整数 `rosicodex:slot`，编号从 0 开始。只有整组最后一个成员的终结者获得一次记录。  
  Standalone detectors support `detect: "tag:<scoreboard_tag>"` and `detect: "loot:<namespace>:<path>"`. Credit goes to the player landing the final direct or attributable projectile hit. For groups, set `members` to 2–24. Supply a shared UUID string in `rosicodex:group` and unique zero-based integer values in `rosicodex:slot` in each entity’s persistent data. Only the player who finishes the last member receives credit.
- **定位 / Lookup**  
  `price: {}` 关闭付费定位。要启用付费定位，在条目里设置材料和数量，例如 `price: {DIAMOND: 4}`。在游戏内使用 `/codex locate`，保持在同一世界的原 X/Z 方块内，30 秒内确认，在结果返回前保持原位并关闭其他界面。取消、超时或复核失败均不扣费。仅从主背包和快捷栏扣除普通材料，成功后进入 `cooldown` 指定的冷却。<br>
  `price: {}` disables paid lookup. To enable it, specify materials and counts in the entry, for example `price: {DIAMOND: 4}`. Use `/codex locate`, stay on the original X/Z block in the same world and confirm within 30 seconds. Stay there with other menus closed until you get a result. Cancellation, timeout and failed verification cost nothing. Only plain items in the main inventory and hotbar are charged. A successful purchase starts the configured `cooldown`.

  顶层 `locate-radius` 默认为 32，范围 0 至 100。0 或空的 `keys` 只查已登记且通过核验的地点；正数调用原版定位，每个条目最多 8 个结构键，再按需追加最多 8 次有界探查。结构条目可选 `locate-spacing: 96`（8–512，按区块填写实际生成间距），用来规划扩展查询；它不会修改生成规则。原版定位未找到时不会自动出售登记旧点。  
  The top-level `locate-radius` defaults to 32 and accepts 0–100. Zero or empty `keys` searches verified registered sites only. Positive values query up to eight structure keys, with at most eight bounded follow-up probes. Entries may specify `locate-spacing: 96` (8–512 chunks; use the actual placement spacing) to guide follow-up searches; this does not change generation rules. Native misses never fall back silently to archived coordinates.

  寻迹仅核验标准 MCA 存档，检查目标区块活动时间和全服探索、售出记录；非标准格式、损坏或缺乏证据的区块会被跳过。预生成和实际到访是不同的，历史记录可能不完整，活动时间也无法证明所有战利品尚在。付款前重新检查。管理员可通过日志中的“寻迹无报价”查看候选排除统计。  
  Verification supports standard MCA storage. It checks target-chunk activity and global exploration and sale records; unsupported, corrupt or unverifiable targets are skipped. Pregeneration and visits differ, historical records may be incomplete, and inhabited time cannot prove that all loot remains. Targets are checked again before payment. See the no-quote log for rejection counts.

  原版定位仅提供 X/Z 导航参考，不能保证全图绝对最近或物资完好。购买不会传送玩家、写入发现记录或解锁图鉴。每次只处理一个查询，同一玩家两次请求间隔至少 5 秒。  
  Native results provide X/Z navigation hints. A search cannot guarantee the closest site in the entire world or intact loot. Buying coordinates does not teleport the player, record a visit or unlock an entry. One search runs at a time, with at least five seconds between requests from the same player.

<a id="link"></a>

## 与 RosiStructGPT 联动 / Connecting RosiStructGPT

1. 安装 [RosiStructGPT 1.12.0](https://github.com/rosidis-0721rosidis-0721/RosiStructGPT)，保留 `auto-sync: true`，使用 `plugins/rosidis/public/structures/local/` 或 `plugins/rosidis/public/structures/packs/` 添加自己的内容。完整重启后，RosiCodex 在本服内存中导入条目，不改写 `config/codex.yml`。<br>
   Install [RosiStructGPT 1.12.0](https://github.com/rosidis-0721rosidis-0721/RosiStructGPT), leave `auto-sync: true` enabled and add your own content to `plugins/rosidis/public/structures/local/` or `plugins/rosidis/public/structures/packs/`. After a full restart, RosiCodex imports entries locally in memory and leaves `config/codex.yml` untouched.
2. 每个启用的住宅和模块中的每个结构定义各生成一条基础资料。仅有模板池或 NBT 文件不会新增条目。住宅可在 `building.yml` 设 `codex: false`。未知群系规则默认归入“特殊”，管理员可手动调整。条目不会自动获得价格、剧情或首领。  
   Each enabled house and each module structure definition produces a basic entry. Template pools and NBT files alone do not create entries. Set `codex: false` in a house’s `building.yml` to exclude it. Unknown biome rules use Special until overridden. Prices, stories and bosses are not invented automatically.
3. 使用 `/codex ids` 获取自动 ID，手写条目时保留它和原识别键。相同 ID、结构键或专属箱子战利品表的手写条目优先。为手写父条目添加首领时使用 `detect: "encounter:<profile_id>"`，其中模板 ID 来自 `plugins/rosidis/public/bosses/encounters.yml`。<br>
   Use `/codex ids` to find the generated ID. Keep that ID and its detection keys when writing a manual override. Manual entries take priority on matching IDs, structure keys or chest loot tables. To link a boss to a manually defined parent, use `detect: "encounter:<profile_id>"` with a profile from `plugins/rosidis/public/bosses/encounters.yml`.
4. 在控制台检查 `rosistructgpt` 和 `rosicodex status`。修改图鉴后可重读图鉴。修改生成模板或结构定义需完整重启。未连接时可独立使用手写目录。  
   Check `rosistructgpt` and `rosicodex status` in the console. Reload the journal after editing its configuration. Changes to generation templates or structure definitions require a full restart. Manual entries work without the integration.

<a id="conditions"></a>

## 组合条件与接口 / Conditions and API

保留 `plugins/rosidis/public/config/codex.yml`。单独图鉴模块放在 `plugins/rosidis/public/stories/packs/*.yml`，使用相同的 structures 和 bosses 字段。模块 ID 使用命名空间，例如 `example:entry`。若同一模块已经通过结构插件导入，请勿再次安装。下方是条件语法，请按自己的条目 ID 替换引用。

Keep `plugins/rosidis/public/config/codex.yml`. Standalone journal modules belong in `plugins/rosidis/public/stories/packs/*.yml` and use the same structures and bosses fields. Module IDs use a namespace, such as `example:entry`. Install a module only once, either locally or through structure sync. Replace references in the following condition with your actual entry IDs.

```yaml
unlock:
  all:
    - {visits: 'example:entry', count: 3}
    - any:
        - {kills: 'example:actor', count: 1}
        - {discovered: 'example:other'}
        - {unlocked: 'example:related'}
```

| 字段 / Field | 中文 | English |
|---|---|---|
| `all`, `any` | 全部满足或满足一项。允许嵌套，拒绝解锁循环。 | Require all conditions or any one condition. Nesting is supported. Cyclic unlock references are rejected. |
| `visits`, `kills` | 不同地点数与首领击败次数。默认 1。按玩家记录。 | Count distinct sites or boss victories per player. The default count is 1. |
| `discovered`, `unlocked` | 前者要求已到访或击败，后者要求目标条目已经解锁。 | The first requires a visit or victory. The second requires the referenced entry to be unlocked. |

条件控制隐藏故事。没有条件时，首次到访或击败即解锁。购买坐标不计入到访。内置到访按世界 UUID 和登记范围中心去重。已保存的解锁不会因升级或门槛提高被撤销。旧记录只有首次到访时间时，无法还原历史地点数。

Conditions control hidden stories. Without a condition, a first visit or victory unlocks the story. Buying coordinates does not count as a visit. Native visits use the world UUID and the center of the registered bounds to distinguish sites. Saved unlocks survive upgrades and stricter requirements. A previous first-visit timestamp cannot reconstruct historical site counts.

### Java API

从已启用的 RosiCodex 插件实例调用下列公开方法。只允许受信任的同服插件提交记录。每个事件只选一种统计来源。  
Call these public methods on the enabled RosiCodex plugin instance. Use trusted server plugins and a single reporting path for each event.

```java
Set<String> capabilitiesV1();
AutoCloseable registerPageV1(Plugin owner, Material icon, String label, Consumer<Player> action);
Map<String,Map<String,String>> directoryV1();
boolean openLookupV1(Player player, String entry);
AutoCloseable listenPurchasesV1(Plugin owner, Consumer<Map<String,String>> listener);
boolean recordV1(UUID player, String source, String eventId,
                 String action, String entry, String instance);
Map<String,String> progressV1(UUID player, String entry);
AutoCloseable listenV1(Plugin owner, Consumer<Map<String,String>> listener);
```

- `visit` 使用稳定地点 ID。`kill` 的地点可传空字符串。来源名称应稳定，事件 ID 在同一玩家和来源下唯一。重试复用原 ID。调用方只为最后一击玩家记功。重复事件返回 false。  
  Use a stable site ID for `visit`. An empty instance string is allowed for `kill`. Keep the source name stable. Event IDs must be unique per player and source. Reuse the same ID on retries. Credit only the final attacker. Duplicate events return false.
- 查询返回 entry、first、visits、kills 和 unlocked。未知条目返回空映射。每个插件一个监听器，事件包含 player 和 entry。停用时关闭返回的句柄。回调在触发线程执行，访问世界或实体前请切换到正确的 Folia 调度器。  
  Queries return entry, first, visits, kills and unlocked. Unknown entries return an empty map. Each plugin can register one listener. Events contain player and entry. Close the handle when disabling the integration. Callbacks run on the calling thread. Use the appropriate Folia scheduler before accessing worlds or entities.

#### 目录与成交 / Directory and sales

用 `capabilitiesV1()` 检查方法名。旧版缺少该方法时可探测所需的公开签名。无需读取实现字段或比较插件版本号。

Check method names with `capabilitiesV1()`. On older builds, check the individual public signatures. This avoids coupling extensions to internal fields or plugin versions.

| 方法 / Method | 中文 | English |
|---|---|---|
| `registerPageV1` | 每个扩展可在首页注册一个入口。多个扩展自动进入子页。按钮回调在玩家调度器运行，扩展自行复验权限，停用时关闭句柄。 | One home entry per extension. Multiple providers share a submenu. Check permissions in the callback on the player scheduler. Close the handle on disable. |
| `directoryV1` | 返回按条目 ID 索引的只读快照。包含 `name`、`kind`、`parent`、`section`、`lookup`、`keys` 和 `chests`。后两项以逗号分隔。 | Immutable snapshot by entry ID. `lookup` indicates paid lookup. `keys` and `chests` are comma-separated. No site positions or narrative fields are returned. |
| `openLookupV1` | 返回 true 只表示已安排玩家界面任务，仍需玩家确认和正常校验。 | True means the player task was scheduled. Normal confirmation and checks still apply. |
| `listenPurchasesV1` | 成交后通知一次。只含 `player`、`entry` 和 `time`（Unix 毫秒）。与解锁通知独立，每个插件可注册一个成交回调，停用时关闭句柄。 | One live callback per plugin receives `player`, `entry` and `time` in Unix milliseconds after successful payment. The event excludes coordinates and is separate from unlocks. Close the handle on disable. |

<a id="upgrade"></a>

### 升级与检查 / Upgrade and checks

1. 停服备份，保留所有旧文件，只替换 JAR，完整重启。使用 `rosicodex ids` 查看生效的 ID。<br>
   Stop the server, make a backup, retain all legacy files, replace the JAR and restart. Run `rosicodex ids` to see active IDs.
2. 格式 1 和 2 的条目会按结构键、专属战利品表或识别器匹配手写条目。必要时在顶层设置 `bindings: {'example:entry': old_id}` 以保留旧键。只允许一对一关联。运行 `rosicodex preview` 后再用 `rosicodex reload`。预检包含本地图鉴与当前结构插件已提供的格式 1 和 2 数据。旧式模块在连接时单独导入。<br>
   Format 1 and 2 entries match manual records by structure key, dedicated loot table or detector. Set a top-level binding such as `bindings: {'example:entry': old_id}` to keep an old key when needed. Only one-to-one bindings are supported. Run `rosicodex preview` before `rosicodex reload`. Preview checks local entries and currently available format 1 and 2 data. Legacy modules are imported separately on connection.
3. 重载失败会保留现有目录。启动校验失败时尝试读取 `system/cache/journal-cache.yml` 或手写目录。缓存不保存个人进度。顶层 `scan-budget` 范围 0 至 96，0 关闭后台扫描。用 `rosicodex status` 查看扫描统计。该预算仅控制图鉴工作量。<br>
   Failed reloads keep the active catalog. If validation fails at startup, the plugin tries `system/cache/journal-cache.yml` or the manual catalog. The cache excludes player progress. The top-level `scan-budget` accepts 0–96. Zero disables background scans. Check scan statistics with `rosicodex status`. The budget applies only to journal scans.

<a id="checks"></a>

## 维护与构建 / Maintenance and build

- 备份 `plugins/rosidis/public/`。`players/codex/progress.properties` 保存个人记录和冷却，`worlds/locations.txt` 保存位置。请勿将这些文件提交到公开仓库。<br>
  Back up `plugins/rosidis/public/`. Personal progress and cooldowns live in `players/codex/progress.properties`, and coordinates in `worlds/locations.txt`. Keep both out of public repositories.
- 若位置为空，确认当前维度、世界、结构 ID 与搜索设置。旧玩家的历史战绩无法从世界存档推算。  
  If lookup returns no results, check the dimension, world, structure ID and search settings. Past personal victories cannot be reconstructed from a world save.
- 以 JDK 21 和 Maven 在项目根目录执行 `mvn clean verify`。产物为 `target/RosiCodex-0.7.0.jar`。使用离线回归测试，具体服务端分支仍需实测。<br>
  With JDK 21 and Maven, run `mvn clean verify` at the repository root. The output is `target/RosiCodex-0.7.0.jar`. Run the offline regression suite and verify the result on your particular server build.
