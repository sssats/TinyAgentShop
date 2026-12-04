# Business rules

How TinyAgentShop decides what to show and what to do, for whoever changes the plugin. It describes the rules
and where they live. The checked list of user-visible behavior is `docs/user-stories.md`; this page explains the
model behind it.

## The session model

TinyAgentShop keeps no sessions of its own. Every 3 seconds it asks Claude Code what exists and rebuilds the list
from two sources:

| Source | What it gives |
|---|---|
| `claude agents --json --all` | **background** entries (`kind: background`): short id, session id, name, cwd, `state`, `status`, `startedAt`, and a `pid` while the process runs; **interactive** entries (`kind: interactive`): a plain `claude` process with its session id, pid and `status` (`busy` / `idle` / `waiting`) |
| `~/.claude/projects/*/*.jsonl` | one transcript per conversation that has at least one user message: session id, cwd, file mtime, title |

The scan covers every project directory on the machine, so the list shows conversations from all directories,
not only this project's. A transcript title is the last `/rename` title, else the last title Claude generated.

The two are merged into one `Agent` per conversation:

- A background entry becomes an `Agent` with `background = true`. Its title is the first that applies: the
  background name (if not blank and not equal to the short id), the transcript title, "New session · *time*".
  `live` means it has a pid. `fresh` means it has no transcript yet: nobody has sent the first prompt.
- A transcript with no background entry becomes an `Agent` with `background = false`: a saved conversation.
- An interactive entry is never a row of its own. It marks the row with the same session id as **open
  elsewhere** (another terminal, or JetBrains Air when the process's parent is an `air-session` process), unless
  the process belongs to one of this IDE's own tabs.
- `lastActivity` is the transcript mtime (for background sessions, the later of that and `startedAt`). It orders
  sessions inside a group and drives auto-stop.

If `claude agents` fails, the refresh is skipped and the previous list stays. If the transcript scan fails, the
list is built from `claude agents` alone.

### The two modes

The setting **Run Sessions in Background** (`StoreState.attach`, on by default) decides how a tab talks to a
session. It applies to sessions opened after it changes; open tabs keep their mode.

| | Background on | Background off |
|---|---|---|
| New session | `claude --bg [-n name] [-w [worktree]]`, then the tab runs `claude attach <id>` | the tab runs `claude --session-id <new uuid> [-n] [-w]` |
| Open a saved conversation | `claude --bg --resume <session id>`, then `claude attach` | the tab runs `claude --resume <session id>` |
| Close the tab | detaches; the session keeps running | the `claude` process ends with the tab |

In this page, a **tab-run session** is one whose `claude` process is run by one of our tabs (background off).

### Status

`Agent.kind` gives every row one status. The first rule that matches wins:

| # | Condition | Status |
|---|---|---|
| 1 | an optimistic action is in flight (`override`) | that status (starting, stopped) |
| 2 | tab-run session | waiting if `localWaiting`, else running if busy, else idle |
| 3 | open elsewhere | running if that process is busy, else idle |
| 4 | not a background session | saved conversation |
| 5 | auto-stopped while waiting (`parked`, from `StoreState.parkedWaiting`) and not live | waiting |
| 6 | `state: blocked` and `fresh` | idle |
| 7 | `state: blocked` | waiting |
| 8 | live, `state` working / running / busy, and `status` not idle | running |
| 9 | `state: stopped` / `done` | stopped / done |
| 10 | anything else | idle |

Rule 8 checks `status` because `state` can stay `working` after a turn has ended.

**Waiting for a tab-run session** (`SessionRules.localWaiting`). A plain `claude` process goes back to `idle` when
a turn ends, and a turn shorter than the 3-second poll is never seen as `busy`. So the plugin keeps, per tab-run
session, a timestamp `seenMtime`: when the user last had the tab on screen. The session is waiting when the
process reports `waiting` (a question or permission prompt is open), or when it is idle and the transcript mtime
is later than `seenMtime`. The first time a refresh finds the session, `seenMtime` is set to the transcript's
current mtime, so a tab that has just opened is not waiting.

A tab is **on screen** when it is selected in the visible tool window, or is a selected editor file (`seen` in the
code). Then `seenMtime` moves to now and the waiting clears at once. A background session's waiting comes from `state: blocked` and
is cleared only by Claude Code.

## The list

`ListLayout` builds the groups; the tool window turns them into tree rows.

**Group order**

1. User folders, in the user's order, shown even when empty. A subfolder is shown inside its parent, before the
   parent's own sessions.
2. The project section: sessions whose cwd is the project directory or below it and that are in no folder. Left
   out when there are none.
3. One section per other directory, sorted by the directory's own name, ignoring case.
4. "Temporary directories": every session under `java.io.tmpdir`, compared in its long form so that an 8.3 short
   path still matches. Always last.

Sections never reorder by activity: rows must not jump under the mouse.

**Membership.** A session in a folder is shown only in that folder, wherever its cwd is. A folder label that
points at a deleted folder counts as no folder. Archived sessions are left out unless Show Archived is on; then
they stay in place, grayed. A session just archived stays visible for 1.2 s (`ARCHIVE_LINGER_MS`).

**Open and closed.** The project section and folders start open, other sections start closed. A toggle is stored
per group key (`folder:<id>`, `project`, `dir:<cwd>`, `dir:<temp>`) in `StoreState.expanded`. A closed group still
counts its sessions (subfolders included) for its summary: the number of waiting sessions, else a spinner while
any runs or starts.

**Length.** A group shows its 5 most recently active sessions (`GROUP_LIMIT`), then "Show more", which shows 20
more on each click (`MORE_STEP`); once all are shown it becomes "Show less". For a folder that limit applies to its
own sessions, not its subfolders'. The choice is not saved.

**Search** filters on the client: a session is listed when its title has the text (ignoring case), and every
session of a folder or section whose name has it. Groups with nothing found are left out (empty folders too); the
others are shown open and complete, without "Show more", with the match highlighted. Closing the search keeps
a session picked among the results selected; otherwise the selection from before the search comes back.

**Show in Session List** (session tab menu, tool window header) brings the list forward and selects that session's
row: it opens the folders and section it is in (and saves them open), clicks "Show more" until the row is listed,
and keeps the row visible even if it is archived and Show Archived is off, until another session is shown.

**Row tag.** A row shows where it lives when its group does not say it: a session in a folder whose cwd is outside the project shows
its directory; a row in "Temporary directories" shows which one. Paths under the home directory start with `~`.

## Folders and other labels

Claude Code knows nothing about folders or the archive. They are labels the plugin keeps per project in
`.idea/workspace.xml` (`SessionStore`, component name `ClaudeSessions`), keyed by the full session id.

- **Folders** have an id, a name and a parent (`""` = top level), and can be nested. Deleting a folder (always
  confirmed) moves its subfolders and its sessions up one level; no session is deleted.
- **Folder order** is the order of `StoreState.folders`. Dropping a folder between two folders places it there,
  under the same parent (`SessionStore.placeFolder`); dropping it onto a folder makes it a subfolder there; dropping it on a section moves it to the top level. In
  the last two cases its position in `StoreState.folders` stays where it was. A folder never goes into itself or one of its subfolders.
- **Sessions** move by drag and drop: onto a folder, onto a session row (into that row's folder), onto "Show
  more" (that folder), or onto a section (out of every folder).
- **Clean-up.** When a refresh returns a non-empty list, labels of conversations that no longer exist are dropped:
  folder, archive, `parkedWaiting`. An empty list never cleans anything, so a failed scan cannot wipe labels. A
  folder label is also kept while the session is starting, while it is a `fresh` tab-run session, and for 10
  minutes after the plugin last created, attached, closed or woke it (`touched`), because it may briefly be missing
  from the list.

## Creating and opening

**New session.** The toolbar "+" starts one in the project directory; a section's "+" in its directory; a
folder's "+" in the project directory, placed in that folder. Nothing happens without a project directory. The
tab opens where new sessions open (Open Sessions in Editor).

- Background on: a "starting…" row and tab appear at once. When `claude --bg` reports the short id, the tab
  attaches. On failure both go away and an error balloon offers Retry.
- Background off: the plugin picks the session id, so the row ("New session", idle) and the tab appear at once.
  That placeholder stays until the first prompt creates a transcript, which then becomes the row; it goes with
  the tab if the tab is closed first. In the rest of this page such a session is **fresh**.

**Open** (double-click, Enter, or the context menu). A session already open gets focus where it is; Open in
Editor / Open in Tool Window move it. Otherwise it opens where it was last open (`placeOf`), else where new
sessions open. Then:

1. Open elsewhere: not opened. A warning balloon names the other terminal or Air.
2. Its `parkedWaiting` mark is removed.
3. One of:

- Background off: `claude --resume` in the tab. If a live background session holds the conversation, it is
  stopped first, because two processes cannot share one conversation. If it is working, the user chooses: Stop
  and Open Here, Attach Instead (default), or Cancel. While tabs are being restored there is no question: it
  attaches.
- Background on, saved conversation: `claude --bg --resume` (the tab shows "Waking up…"), then `claude attach`.
- Background on, background session: `claude attach`. A stopped one is attached as it is; whether attaching wakes
  it is up to Claude Code.

Every failed step closes the tab and shows an error balloon with Retry.

**Move and reattach.** Moving a tab between editor and tool window closes it and opens it in the other place.
For a tab-run session that restarts `claude --resume`; a fresh one runs its original command again, because its
session id is still unused. Reattach does the same in place. A starting tab is not moved or
reattached.

**Stop and delete** are optimistic: the row shows the result at once and comes back with an error balloon if the
CLI call fails. Stop runs `claude stop`; delete (background sessions only, after confirmation) runs `claude rm`
and also closes the tab.

**Rename** types `/rename <name>` into the session, opening it first if needed, so Claude Code, `/resume` and the
list agree. `/rename` writes a title into the transcript, which the list shows for saved and tab-run sessions. For
a background session the list prefers the background name, so its row follows only if Claude Code also changes
that name.

## Attention

**Notification.** When a session's status changes to waiting, the plugin shows a balloon (title, "Waiting for
you", Open) and a system notification ("Agent Shop"). It stays silent for:

- the first list after the IDE starts;
- a session seen for the first time;
- a session whose tab is on screen;
- archived sessions;
- sessions auto-stopped while waiting (`parked`).

**Badge.** The tool window icon carries a badge while any non-archived session is waiting. Tab icons show waiting
(orange dot) or running and starting (spinner).

## Auto-stop

A background session is stopped by the plugin (`SessionRules.idleToStop`) when all of these hold:

- it is live and not running;
- it is not open in a tab here or anywhere else;
- more than 15 minutes have passed since the later of its last activity and its last attach, detach, close or
  wake-up here.

Waiting sessions are stopped too. They are recorded in `parkedWaiting` (`parked` on the row) and keep showing as waiting until they are
opened or woken. A balloon lists the stopped sessions and offers Undo, which resumes them with
`claude --bg --resume`.

Auto-stop does not run until the tabs of the last run are restored, so it cannot stop a session that is about to
be reopened. The refresh only decides who to stop; the `claude stop` calls run on their own thread, so the list
keeps updating meanwhile, and a session being stopped is not picked again. The limit is the constant
`AUTO_STOP_MINUTES` (15).

## Restart

The open tabs (`StoreState.openTabs`: id, cwd, editor or tool window) are saved on every change, except starting
tabs and fresh tab-run sessions, which have nothing to reopen. After the first successful
`claude agents`, the tabs are reopened in the same places; a tab whose session no longer exists is skipped. Until
that restore has run, the saved list is not rewritten, and it is not rewritten while the project closes.

## Gaps and leftovers

- `StoreState.filter` and `StoreState.collapsed` are pre-0.4 and pre-0.3 state, kept for migration only.
- Most rules that need the IDE or the Claude Code CLI have no automated tests; `docs/user-stories.md` marks which
  are checked by hand.

## Where the rules live

| Rule | Code | Tests |
|---|---|---|
| Parsing `claude agents`, status (`Agent.kind`) | `ClaudeCli.kt` | `AgentsJsonTest`, `AgentStatusTest` |
| Transcript scan, titles, git branch | `SessionCatalog` in `SessionDetails.kt` | none |
| Merge, refresh, label clean-up | `SessionManager.refreshLocked`, `migrateAndClean` | none |
| Waiting of tab-run sessions, who auto-stops, who is notified | `SessionRules.kt` | `SessionRulesTest` |
| Optimistic state, fresh tab-run sessions | `SessionOverlay.kt` | `SessionOverlayTest` |
| Tabs that run `claude` themselves | `DirectTabs.kt` | `DirectTabsTest` |
| Notifications, badge, seen | `SessionManager.notifyTransitions`, `seen`, `updateBadge` | rule only |
| Groups, order, limits, tags | `ListLayout.kt` | `ListLayoutTest` |
| Folders, archive, saved state | `SessionStore.kt` | `SessionStoreTest` |
| Create, open, move, stop, delete, restore, rename | `SessionManager.kt` | none |
| Tree, toggles, gaps, Show in Session List | `SessionsToolWindow.kt`, `ListNodes.kt`, `ListWidgets.kt` | none |
| Drag and drop | `SessionListTransfer.kt` | none |
| Terminal command and environment | `SessionView.kt`, `SessionHost.kt` | none |
