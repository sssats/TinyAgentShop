# Tiny Agent Shop

A JetBrains IDE plugin for [Claude Code](https://docs.claude.com/en/docs/claude-code/overview) CLI sessions. It lists every
conversation you've had in your projects, lets you sort them into folders and an archive, and opens each one as a
terminal tab in the tool window or the editor.

![The session list](docs/screenshots/list.png)

## What it does

- **Every conversation in one list.** The list is read from Claude Code's own transcripts. The plugin needs no
  setup and doesn't change the transcripts. Your folders come first. Then the current project, then other
  directories, and temporary directories last. Each group shows its five most recent sessions; "Show more" adds 20.
- **Status at a glance.** A spinner means Claude is working. An orange dot means it's waiting for you. The same
  marks show on tab icons, and the tool window icon gets a badge while a session is waiting.
- **Folders and an archive.** You can nest folders, and drag and drop sessions and folders to put them in order. Archiving hides
  a session without deleting it. These labels are stored in the project's `.idea/workspace.xml`; Claude Code never sees them.
- **Tabs where you want them.** A session opens in the tool window or in the editor area, and can move between
  them. "Show in Session List" finds a tab's session in the list.
- **Background sessions (optional).** With background mode on, sessions run as `claude --bg`. Tabs attach to them,
  so closing a tab or the IDE doesn't stop Claude. Idle sessions can be stopped automatically after a while.
- **Search and keyboard.** Ctrl+F filters the list and highlights matches. Up / Down move through every row,
  Left / Right close and open groups, Enter opens, F2 renames, Ctrl+Delete archives, Delete deletes a folder or a background session.

| Search | Session actions |
|---|---|
| ![Search highlights matches and keeps only the groups where something was found](docs/screenshots/search.png) | ![Context menu of a background session, with its keys](docs/screenshots/menu.png) |
| **New session or folder** | **Archive** |
| ![The "+" menu: New Session, New Session in Directory, New Folder](docs/screenshots/new.png) | ![Show Archived lists archived sessions in place, grayed](docs/screenshots/archive.png) |

The screenshots use made-up sessions (`tools/ui/run-sandbox.sh --demo`).

## Requirements

- A JetBrains IDE, build 2026.3 (263) or newer. It is developed and tested in Rider.
- [Claude Code](https://docs.claude.com/en/docs/claude-code/overview) installed, with `claude` on the `PATH` or in
  `~/.local/bin`.

## Install

Download `TinyAgentShop-<version>.zip` from [Releases](https://github.com/sssats/TinyAgentShop/releases). Install it
with **Settings → Plugins → ⚙ → Install Plugin from Disk…**, then open the **Agent Shop** tool window.

## Build

```
./gradlew buildPlugin
```

The zip goes to `build/distributions`. The build compiles against a locally installed IDE, not a downloaded one.
Set `riderPath` in `gradle.properties` to your install. Running the build needs JDK 25; the IDE's bundled JBR works.

`./gradlew test` runs the unit tests. `tools/ui` holds the scripts used to check the UI in a sandbox IDE
(Windows). `tools/ui/run-sandbox.sh --demo` starts it with made-up sessions, the ones on the screenshots.

How the plugin behaves is written down in [docs/business-rules.md](docs/business-rules.md) and
[docs/user-stories.md](docs/user-stories.md).

## License

[MIT](LICENSE)
