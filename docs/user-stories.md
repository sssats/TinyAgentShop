# User stories

How the plugin behaves **now** (0.8.3): the baseline a refactoring must keep. Not a wish list: where today's
behavior looks odd, it is written down as it is and marked *(as is)*.

Each criterion says how it is checked:

- **unit**: an automated test in `src/test` (`./gradlew test`)
- **ui**: checked in the sandbox IDE (`tools/ui/README.md`), by a person or a script
- **manual**: needs a real Claude session, real time, or depends on the Claude Code CLI; checked by hand

Two modes matter throughout. **Background on** (default): sessions run as `claude --bg` and a tab runs
`claude attach`. **Background off**: a tab runs `claude` itself (`--session-id` / `--resume`). The toggle (Run
Sessions in Background) applies to sessions opened afterwards.

## The list

### L1. Sessions are grouped like in the Claude app
- Order: user folders (in the user's order, shown even when empty); then the project section, named after the
  project directory, holding sessions of the project and its subdirectories that are in no folder (left out when
  there are none); then one section per other directory, sorted by the directory's own name ignoring case; then one
  "Temporary directories" section for everything under `java.io.tmpdir` (compared in its long form: an 8.3 short name still matches). **unit**
- Top-level groups are separated by an empty gap; it cannot be selected or hovered, and Up / Down step over it.
  **ui**
- A session in a folder is shown only there; a label pointing at a deleted folder counts as no folder. **unit**
- Sections do not change order when sessions become active. **unit**
- Archived sessions are hidden unless Show Archived is on; then they are shown in place, grayed. **unit** / **ui**

### L2. Groups open and close
- Every click on a folder or section header toggles it (on release over the row it was pressed on: a quick second
  click counts, a drag does not), except in the right-edge zone (see L5). Keys: Up / Down go
  through every row (over the gaps); Left closes an open group, or from a row inside goes to its group's header;
  Right opens a closed group, or steps into an open one; Enter opens a session or toggles a group / "Show more";
  F2 renames the selected session or folder. The state is remembered per group in the project's workspace. **ui**, layout
  **unit**
- The project section and folders start open; other directories start closed. **unit**
- A closed group, when not hovered, shows "● N" waiting (archived excluded) or else a spinner while anything runs
  or starts; a closed folder counts its subfolders too. Otherwise the header shows the time of the latest
  activity. **ui**

### L3. Long groups stay short
- A group shows its 5 most recently active sessions (a folder: its own, not its subfolders'), then "Show more"
  (no count), which shows 20 more on each click; once all are shown, "Show less". Enter or a press anywhere on that row toggles it. The choice is
  forgotten when the panel is recreated or the IDE restarts. **unit** / **ui**

### L3a. Search
- The search button next to "+" (or Ctrl+F in the list) shows a field above the list. Typing filters on the client:
  sessions whose title has the text, plus all sessions of a folder or section whose name has it. Groups with
  nothing found are hidden, the rest are open and complete (no "Show more"); the match is highlighted. Down / Enter
  go to the first session found (Enter opens it). Esc or the clear button closes the search: the session picked
  among the results stays selected, otherwise the selection from before the search comes back. Nothing found:
  "Nothing found"; an empty list: "No sessions yet". **unit** (filter), **ui**

### L4. Rows fit the panel
- No horizontal scrolling; rows are as wide as the panel, long titles are cut; rows are flat (no tree arrows,
  own indent). **ui**

### L5. Row hover actions (right edge)
- Session row: an archive checkbox; a click toggles archive. Hidden for starting sessions, always shown when
  archived. A session just archived stays in the list, checked and grayed, for 1.2 s (a second click undoes it).
  **ui**, the list part **unit**
- Folder, or section with a directory: "+" starts a new session there (folder: in the project directory, put
  into that folder). The Temporary section has no "+". **ui**
- Row status icons and the closed-group summary are hidden while the row is hovered. **ui**

### L6. Folders and drag and drop
- Folders can be nested, renamed (F2), deleted (Delete key / context menu, after a confirmation). Deleting a
  folder moves its subfolders and sessions one level up; no session is deleted. **ui**; folder lookups **unit**
- Drop a session on a folder, on a session row (that session's folder), or on "Show more" (that folder); drop on a
  section takes it out of folders. A folder cannot go into itself or a descendant; dropped on a section it goes to
  the top level. **ui**
- Folders are in the user's order, not by name or creation: a folder dropped between two folders (top level or
  inside a folder) goes there; dropped onto a folder, it becomes its subfolder. **unit** (order), **ui** (drop)
- Labels (folder, archive, waiting-when-stopped) of sessions that no longer exist are dropped, except labels made
  in the last 10 minutes and except when the list came back empty. **manual**

## Sessions

### S1. New session
- Toolbar "+": in the project directory. Its menu: New Session… (name, folder, directory, worktree), New Session in
  Directory…, New Folder. Section "+": in its directory. It opens where new sessions open (Open Sessions in Editor).
  Nothing happens when the project has no directory. **ui**
- Background on: `claude --bg` (with `-n` / `-w` from the dialog); the row and tab show "starting…" until the
  command reports the new session's id. **manual**
- Background off: the tab runs `claude --session-id <new id>`; the row shows "New session", idle, until
  `claude agents` lists it (no "starting"). **ui**

### S2. Open a session
- Double-click, Enter, or the context menu (Open / Open in Editor / Open in Tool Window) opens a session where it
  was last open (else where new sessions open); a single click only selects. An open one gets focus where it is;
  Open in Editor / Tool Window moves it. **ui**
- A session open in another terminal or in Air is not opened: a warning balloon instead; its row shows an
  "elsewhere" icon. **manual**
- Saved conversation: background on: `claude --bg --resume`, then `claude attach`; background off:
  `claude --resume` in the tab. On failure: an error balloon with Retry, the tab closes. **manual**
- Background on, a stopped background session is attached directly with `claude attach` (whether that wakes it is
  up to the CLI). *(as is)* **manual**
- Background off, the session runs in the background: working → asked (Stop and Open Here / Attach Instead
  (default) / Cancel; none while restoring: it attaches); not working → stopped without asking and resumed in the
  tab. **manual**

### S3. Move and reattach a tab
- Move (tab context menu / tool window title action): the tab moves to the editor or the sidebar. Background on:
  the old tab closes, a new `claude attach` opens. Background off: restarted with `claude --resume` (an untyped new
  session runs its original command again). A starting tab is focused, not moved. **ui**
- Reattach: background on: a new `claude attach`; off: restarted with `--resume`; ignored while starting. **ui**

- Show in Session List (editor tab menu / tool window title action): the list comes forward with the session's
  row selected and scrolled to; its folders / section are opened and "Show more" is pressed as needed; an archived
  one stays listed while Show Archived is off. **ui**

### S4. Close, stop, delete, archive, rename
- Closing a tab: background on: only detaches, the session keeps running; off: `claude` ends with the tab. **ui**
- Stop (context menu, live sessions): `claude stop`, shown as stopped at once. **manual**
- Delete (Delete key / context menu, background sessions only, not starting): confirm, then `claude rm`; the row
  and tab go at once and come back with an error balloon on failure. **manual**
- Archive / Unarchive from the context menu, the row checkbox or Ctrl+Delete (not while starting). **ui**
- The context menu shows the keys of its items: Enter, F2, Ctrl+Delete, Delete. **ui**
- Rename types `/rename <name>` into the session, opening it first if needed. For background sessions the list
  shows `claude agents`' name over the transcript title, so whether the list follows depends on the CLI. **manual**

## Status and attention

### A1. What each session is doing
- Waiting: orange dot; running or starting: spinner; on the list row and on the tab icon. **ui**
- Background session (`claude agents`): `blocked` is waiting, except before the first prompt (idle). Running needs a
  live process, state working / running / busy and a status other than idle. Stopped, done as such. Open in another
  terminal: running or idle from that process, never waiting. Auto-stopped while waiting: still waiting until it is
  opened or woken. **unit**
- Tab-run session (background off): a question open (`status: waiting`) is waiting; idle with a conversation file
  newer than when its tab was last on screen is waiting, so a turn shorter than the 3 s poll still counts. The first
  sighting is the baseline. **unit**
- Tab-run session: the tab on screen (selected in a visible tool window, or a selected editor file) clears it,
  including when the turn ends while it is on screen. A background session's waiting is cleared only by Claude
  Code. **ui**

### A2. Being told
- On each change to waiting: a balloon (session title, "Waiting for you", Open) and a system notification ("Agent
  Shop"), not for the session on screen, archived ones, auto-stopped ones, a session's first sighting, or anything
  in the first list after the IDE starts. Whether the OS shows it is up to the IDE. **ui** / **manual**
- The tool window icon has a badge while any non-archived session waits. **ui**

### A3. Idle background sessions stop by themselves
- A live background session, not running, not open in a tab here or elsewhere, more than 15 min past the later of
  its last activity and its last attach / detach / close here, is stopped (waiting ones too); a balloon "Stopped N
  idle session(s)" with Undo (`claude --bg --resume`). **unit** (who), **manual** (the rest)
- The limit is the constant 15. The `claude stop` calls do not hold up the list. **manual**
- Nothing is stopped before the last run's tabs are restored. **manual**

## The terminal

### T1. Typing and display
- Shift+Enter in a session (sidebar or editor, both modes) sends Ctrl+J, falling back to a typed line feed; Claude
  Code makes it a new line. **manual**
- Every command a tab runs (`claude attach` too) gets `CLAUDE_CODE_NO_FLICKER=1`: the prompt sits at the bottom of
  the tab. **ui**

## Restart

### R1. Tabs come back after an IDE restart
- Tabs open at the last exit reopen in the same place after the first successful `claude agents`; tabs whose
  session is gone are skipped; untyped new sessions and starting tabs are not saved. The saved list is not rewritten
  before the restore or while the project closes. **ui**
- A background session working at restart is attached without a question, in both modes. **manual**

## Tabs

### T2. Tab strip
- The first tab of the tool window is a pinned home tab (the list), titled "Agent Shop" only when no session tabs
  are open. Session tab titles and icons (tool window and editor) follow the list on each refresh. **ui**
