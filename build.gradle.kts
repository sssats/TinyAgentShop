import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.5.0"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "tinyagentshop"
version = "0.8.3"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

dependencies {
    intellijPlatform {
        local(providers.gradleProperty("riderPath"))
        bundledPlugin("org.jetbrains.plugins.terminal")
        bundledModule("intellij.terminal.frontend")
    }
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_25) }
}

intellijPlatform {
    buildSearchableOptions = false
    instrumentCode = false
    pluginConfiguration {
        changeNotes = """
            <h3>0.8.3</h3>
            <ul>
              <li>Delete key on a folder deletes it, after a confirmation (also asked from the context menu); its
                  sessions and subfolders move one level up</li>
              <li>Ctrl+Delete archives / unarchives the selected session</li>
              <li>The context menu shows the keys: Enter, F2, Ctrl+Delete, Delete</li>
              <li>Closing the search keeps the session picked in the results, or brings back the selection from
                  before</li>
              <li>Empty list says "Nothing found" while searching, otherwise "No sessions yet"</li>
            </ul>
            <h3>0.8.2</h3>
            <ul>
              <li>Keyboard in the list: Up / Down go through every row; Left closes a group, or from inside it goes to
                  its header; Right opens a group, or steps into it; Enter also toggles a group; F2 renames</li>
              <li>Esc closes the search (it only cleared the text)</li>
            </ul>
            <h3>0.8.1</h3>
            <ul>
              <li>Search (button next to "+", or Ctrl+F in the list): filters sessions and folders by name, keeps the
                  groups where something was found and highlights the match; Esc closes it</li>
              <li>New tool window icon: a robot, gray like the other tool window icons</li>
            </ul>
            <h3>0.8.0</h3>
            <ul>
              <li>Show in Session List (session tab menu and tool window header): selects the session in the list,
                  opening its groups as needed</li>
              <li>"Show more" without a count: each click shows 20 more sessions</li>
              <li>Space between the groups of the list (not selectable; arrow keys step over it)</li>
              <li>Folders can be put in any order: drop a folder between two others</li>
              <li>Fix: a session briefly missing from the list could lose its folder</li>
              <li>Auto-stop no longer holds up the list while <code>claude stop</code> runs</li>
              <li>Fix: a session's "waiting" mark could come back for a moment after its tab was shown</li>
              <li>Internals: optimistic state, tab-run tabs, notification rules and drag and drop moved out of the two
                  large classes; unused settings removed</li>
            </ul>
            <h3>0.7.7</h3>
            <ul>
              <li>Sessions in Windows temp directories go to "Temporary directories" also when the temp path is an 8.3 short name</li>
            </ul>
            <h3>0.7.6</h3>
            <ul>
              <li>Sections and folders toggle on every click (a quick second click, or a slightly moving one, was ignored)</li>
              <li>A session archived with the checkbox stays in the list for a moment, checked; a second click undoes it</li>
            </ul>
            <h3>0.7.5</h3>
            <ul>
              <li>No visible change: list layout, status rules and CLI parsing moved into testable code; 39 unit tests; user stories in docs/</li>
            </ul>
            <h3>0.7.4</h3>
            <ul>
              <li>With background mode off, sessions show "Waiting for you" too (a question open, or a turn ended you have not looked at): tab icon, IDE and system notification. Seen when you open the tab</li>
            </ul>
            <h3>0.7.3</h3>
            <ul>
              <li>With background mode off, Claude runs fullscreen in the tab: the prompt stays at the bottom, as with attach</li>
            </ul>
            <h3>0.7.2</h3>
            <ul>
              <li>Sections and folders open and close with one click (the IDE tree would not collapse them); directories start closed</li>
              <li>Directory sections are sorted by name, so they do not swap places under the mouse</li>
              <li>Long titles are cut at the panel edge: no horizontal scrolling</li>
            </ul>
            <h3>0.7.1</h3>
            <ul>
              <li>List: rows no longer shift right or run under the scrollbar; sessions line up with their section; sections and folders collapse with one click again</li>
              <li>Session tabs (tool window and editor) show the status: a spinner while Claude works, a dot when it waits for you</li>
            </ul>
            <h3>0.7.0</h3>
            <ul>
              <li>New list, as in the Claude app: your folders on top, then the project under its own name (its sessions in no folder), then every other directory as a section of its own</li>
              <li>No Recent, Waiting or Running groups: a session shows in exactly one place, its status on the right; a collapsed section shows the waiting count or a spinner</li>
              <li>Section headers: the name with a chevron after it; one click collapses; "+" on hover starts a session in that folder or directory</li>
            </ul>
            <h3>0.6.3</h3>
            <ul>
              <li>Background off: moving or reattaching a tab restarts claude with --resume instead of failing with "claude attach"</li>
              <li>Background off: opening a background session that is working asks first (Stop and Open Here / Attach Instead / Cancel)</li>
              <li>Reattach keeps attaching to the background session, whatever the toggle says now</li>
              <li>Startup: tabs are restored after claude agents answers; sessions that are gone are skipped; auto-stop waits until the tabs are back</li>
              <li>The list refreshes one at a time: no double auto-stop or repeated notifications</li>
            </ul>
            <h3>0.6.2</h3>
            <ul><li>Removed the Refresh button: the list refreshes by itself every 3 seconds and right after every action</li></ul>
            <h3>0.6.1</h3>
            <ul><li>Shift+Enter works again in Rider 2026.3: it presses Ctrl+J in the terminal instead of typing a line feed, which the terminal (kitty keyboard mode) turned into Enter</li></ul>
            <h3>0.6.0</h3>
            <ul>
              <li>"Run Sessions in Background" toggle next to "Open Sessions in Editor". Off: a tab runs claude itself (claude --resume / a new claude), no attach; a running background session is stopped first; closing the tab ends the session</li>
            </ul>
            <h3>0.5.7</h3>
            <ul><li>Removed the experiments: "Use Classic Terminal", "Open in Terminal Tab" and the terminal size log</li></ul>
            <h3>0.5.6</h3>
            <ul>
              <li>A session reopens where it was last open (editor or tool window), also from the "waiting" notification</li>
              <li>"Waiting for you" also shows as a system (Windows / macOS) notification</li>
            </ul>
            <h3>0.5.5</h3>
            <ul><li>Headings ("Recent", "Folders"…) sit flush left in the arrow column and cannot be selected; arrow keys step over them</li></ul>
            <h3>0.5.4</h3>
            <ul><li>Clicking a session that is already open focuses its tab where it is (editor or tool window) instead of moving it</li></ul>
            <h3>0.5.3</h3>
            <ul><li>Debug: terminal size changes are written to idea.log ("TinyAgentShop size")</li></ul>
            <h3>0.5.2</h3>
            <ul><li>"Open in Terminal Tab" in the session menu: attach in a plain tab of the Terminal tool window</li></ul>
            <h3>0.5.1</h3>
            <ul><li>"Use Classic Terminal" in the "+" menu: run sessions in the classic terminal, as the official Claude Code plugin does</li></ul>
            <h3>0.5.0</h3>
            <ul>
              <li>New list layout: Waiting / Running, Recent (5 newest), Folders (your folders + "No folder"), Other directories</li>
              <li>Every group shows its 5 most recent sessions, then "Show N more"</li>
              <li>Folders show the time of the last activity inside; directories show their own name, the full path on hover</li>
              <li>Claude's temporary directories are grouped into one "Temporary directories" folder</li>
              <li>Tighter rows: no empty icon column on the left, status icons on the right; bigger headings; more visible hover</li>
              <li>The header reads "Agent Shop" while only the list is open</li>
            </ul>
            <h3>0.4.4</h3>
            <ul>
              <li>A session in a folder stays in its folder while it runs or waits; the folder shows a spinner or the waiting count</li>
              <li>A new session created in a folder no longer loses its folder before the CLI lists it</li>
              <li>Groups and folders open with one click; rows are 28 px</li>
            </ul>
            <h3>0.4.3</h3>
            <ul><li>Shift+Enter sends a line feed (Ctrl+J) instead of ESC + Enter: no more cleared input or interrupts.</li></ul>
            <h3>0.4.2</h3>
            <ul>
              <li>Home tab: a pinned house icon instead of the "Agent Shop" tab</li>
              <li>Toolbar: "+" on the left; Show archived, editor mode and Refresh on the right</li>
              <li>Flatter list: 30 px rows, rounded hover, small indent, no bold for open sessions</li>
              <li>"Waiting for you", "Running" and "Other directories" are plain subheadings that cannot be collapsed;
                  every other directory is a folder under "Other directories"</li>
              <li>A session open elsewhere (Air, another terminal) shows a small icon on the right instead of a text tag;
                  where exactly is in its tooltip</li>
            </ul>
            <h3>0.4.1</h3>
            <ul>
              <li>Running means running: a live session whose process reports idle is no longer shown as running,
                  even if its state still says "working"</li>
              <li>Sessions open in JetBrains Air are tagged "in Air" (other plain claude processes: "in another terminal")</li>
              <li>Quiet list: icons only for waiting / running / starting; time on hover; folder, branch and directory
                  moved to the tooltip</li>
            </ul>
            <h3>0.4.0</h3>
            <ul>
              <li>Sessions run in the IDE's new terminal (as in the Terminal tool window and Air): lines and boxes without gaps,
                  Ctrl+V pastes a copied image for Claude; the classic terminal stays as a fallback</li>
              <li>Shift+Enter inside a session is a new line for Claude, also in the editor area</li>
              <li>Optimistic actions: "+" opens the tab at once with a "starting…" row; opening a saved conversation,
                  Stop and Delete apply at once. On failure they roll back and an error balloon tells why (Retry for creating)</li>
              <li>"Show archived" toggle instead of the Active / Archived / All filter</li>
              <li>Inside folders: no Today / This week / Older, just the most recently active first</li>
              <li>The first tab of the tool window is its title ("Agent Shop") and leads back to the list; no separate "Sessions" tab</li>
              <li>Auto-stop is always 15 minutes; the gear menu setting is gone</li>
            </ul>
            <h3>0.3.0</h3>
            <ul>
              <li>Renamed to Tiny Agent Shop (tool window "Agent Shop")</li>
              <li>Lists every conversation, like /resume: the project's ones, plus "Other directories"</li>
              <li>Everything opens as a background session: saved conversations via claude --bg --resume</li>
              <li>Sessions open in another terminal are marked and not attached</li>
              <li>Auto-stop of idle background sessions (gear menu: off / 15 / 30 / 60 min), with Undo</li>
              <li>Collapsible groups; Older and Other directories start collapsed</li>
              <li>Fresh sessions no longer count as waiting; unnamed sessions show Claude's title</li>
              <li>Removed the status bar widget</li>
            </ul>
            <h3>0.2.0</h3>
            <ul>
              <li>Session list: "Waiting for you" and "Running" on top; folders (nested) with Today / This week / Older, sorted by status</li>
              <li>Archive checkbox and Active / Archived / All filter; drag &amp; drop of sessions and folders</li>
              <li>"+" on folder hover; split "+" in the toolbar with New Session dialog (folder, directory, git worktree)</li>
              <li>Badge, notification and status bar widget for sessions waiting for you</li>
              <li>Titles generated by Claude, last activity time, git branch</li>
              <li>Tab actions moved to the tool window header and the editor tab menu</li>
            </ul>
            <h3>0.1.0</h3>
            <ul><li>Background sessions, folders, sidebar / editor tabs</li></ul>
        """.trimIndent()
        ideaVersion {
            sinceBuild = "263"
            untilBuild = provider { null }
        }
    }
}

// ./gradlew runIde -PopenProject=<dir>: the sandbox IDE opens that directory (used to look at the UI)
tasks.named<org.jetbrains.intellij.platform.gradle.tasks.RunIdeTask>("runIde") {
    providers.gradleProperty("openProject").orNull?.let { args(it) }
    // -PdemoHome=<dir>: transcripts, `claude` config and a stand-in `claude` come from there (tools/ui/make-demo.py)
    providers.gradleProperty("demoHome").orNull?.let {
        jvmArgs("-Duser.home=$it")
        environment("CLAUDE_CONFIG_DIR", "$it/.claude")
        environment("PATH", "$it${File.separator}bin${File.pathSeparator}${System.getenv("PATH")}")
    }
}
