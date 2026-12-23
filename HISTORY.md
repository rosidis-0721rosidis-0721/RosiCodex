# 可配置史册与残篇 / Configurable chronicle and fragments

RosiCodex 0.7.0 · Minecraft Java 1.21.11 · Java 21

公开版新增史册目录、按到访解锁的章节、带遮挡的文稿及独立校验和重载。没有内置剧情，未创建配置文件时不会显示入口。 / The public release adds a chronicle menu, chapters unlocked by visits, redacted manuscripts, and independent validation and reload commands. No story is bundled; menu entries remain hidden until configuration files are supplied.

## 安装 / Setup

在 `plugins/rosidis/public/stories/` 中自行创建 UTF-8 文件。下方是字段示例，不是成品世界观。 / Create UTF-8 files in `plugins/rosidis/public/stories/`. These are schema examples, not bundled lore.

### history.yml

格式 1 包含编号 0–7 的八个章节，0 为序章，7 与序章初始开放，1–6 需要到访各自列表中任一条目。保留章节编号和条目 ID，才能沿用进度。 / Format 1 contains eight chapters numbered 0–7. Chapter 0 is the prologue. Chapters 0 and 7 are initially available; chapters 1–6 require a visit to any of their listed entries. Keep chapter numbers and entry IDs stable to retain progress.

```yaml
format: 1
title: Example
author: Author
chapters:
  - {era: 0, name: Intro, subtitle: Introduction, pages: ['Your text']}
  - {era: 1, name: One, subtitle: Chapter one, sites: ['example:site'], pages: ['Your text']}
  - {era: 2, name: Two, subtitle: Chapter two, sites: ['example:site'], pages: ['Your text']}
  - {era: 3, name: Three, subtitle: Chapter three, sites: ['example:site'], pages: ['Your text']}
  - {era: 4, name: Four, subtitle: Chapter four, sites: ['example:site'], pages: ['Your text']}
  - {era: 5, name: Five, subtitle: Chapter five, sites: ['example:site'], pages: ['Your text']}
  - {era: 6, name: Six, subtitle: Chapter six, sites: ['example:site'], pages: ['Your text']}
  - {era: 7, name: Seven, subtitle: Chapter seven, pages: ['Your text']}
```

将 `example:site` 改为 `rosicodex ids` 列出的非首领条目 ID。可为每章配置 1–8 个地点。每段正文自动分页，每章最多 80 页。 / Replace `example:site` with a non-boss entry ID shown by `rosicodex ids`. Each locked chapter can list 1–8 sites. Paragraphs paginate automatically, with up to 80 pages per chapter.

### lost-book.yml

```yaml
format: 1
title: Fragment
author: Author
seals:
  clue: 'example:site'
  future: pending
ending-ready: false
leaves:
  - name: Page
    pages:
      - |-
        〔clue|Text〕
        〔future|████〕
        〔all|████〕
```

印记采用 `〔id|正文〕`；地点到访后显示对应文字。未公开的印记用 `pending` 和实际黑块保存，不能写入仍未发布的原文。所有印记已绑定且 `ending-ready: true` 时，末段才可在全部到访后显示（此时应填入末段正文）。每页最多八行，超宽会被拒绝。 / Use `〔id|text〕` to bind a passage to a visit. For unpublished passages, use `pending` and literal block characters, not hidden original text. The ending becomes available after all bound sites have been visited, only when `ending-ready: true` and the ending text is supplied. Each page permits up to eight lines; overly wide lines are rejected.

## 指令 / Commands

| Command | 中文 | English |
|---|---|---|
| /codex history | 打开史册目录 | Open the chronicle |
| /codex history 1 | 阅读已解锁的第 1 章 | Read unlocked chapter 1 |
| /codex lost | 阅读遮挡文稿 | Read the redacted manuscript |
| rosicodex history check | 只检查史册 | Validate chronicle without applying |
| rosicodex history reload | 应用史册 | Reload chronicle |
| rosicodex lost check | 只检查文稿 | Validate manuscript without applying |
| rosicodex lost reload | 应用文稿 | Reload manuscript |

管理指令需要 OP 或 `rosicodex.admin`；正常阅读不需权限。重载失败保留当前有效内容；史册额外保存最后有效版本。未绑定地点不会自动解锁。阅读和购买坐标不会增加到访、击败或物品消费记录。 / Administrative commands require OP or `rosicodex.admin`; reading does not. Failed reloads preserve the active valid content; the chronicle also stores a last-known-good copy. Unbound sites do not grant discoveries. Reading and purchasing coordinates do not themselves grant visits or victories; reading incurs no item cost.

两插件继续通过 `codexJournalV1` 和原有进度接口联动，不强依赖另一款插件。注意：格式 1 的史册固定八章；不属于通用任务编辑器。 / Both plugins retain the `codexJournalV1` integration and progress API without a mandatory dependency on one another. Note that chronicle format 1 has eight fixed chapter slots; it is not a general-purpose quest editor.
