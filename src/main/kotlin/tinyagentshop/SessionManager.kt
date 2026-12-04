package tinyagentshop

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectCloseListener
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.BadgeIcon
import com.intellij.ui.JBColor
import com.intellij.ui.content.Content
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.content.ContentManagerEvent
import com.intellij.ui.content.ContentManagerListener
import com.intellij.util.concurrency.AppExecutorUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

const val TOOL_WINDOW_ID = "Agent Shop"
const val NOTIFICATION_GROUP = "Tiny Agent Shop"
/** A live background session nobody looks at is stopped after this many idle minutes; opening it wakes it up. */
const val AUTO_STOP_MINUTES = 15
val CLAUDE_ICON = IconLoader.getIcon("/icons/claude.svg", SessionManager::class.java)
/** The tool window icon: a robot, gray like the other tool window icons. */
val TOOL_WINDOW_ICON = IconLoader.getIcon("/icons/toolWindow.svg", SessionManager::class.java)
val WAITING_COLOR = JBColor(0xC77A14, 0xE5A14D)

/** Where a session is shown. Exactly one of [content] / [file] is set; [host] is null until the editor is built. */
private class Opened(val host: SessionHost?, val content: Content?, val file: SessionFile?) {
    val inEditor get() = file != null
    val view get() = host?.view
}

@Service(Service.Level.PROJECT)
class SessionManager(val project: Project) : Disposable {
    val store get() = SessionStore.get(project)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val opened = LinkedHashMap<String, Opened>() // EDT only
    @Volatile private var openIds: Set<String> = emptySet() // copy of opened.keys for the poller
    /**
     * Short id -> when we last attached, detached, closed or woke it. Auto-stop counts idle time from here too, and
     * a folder label stays for 10 minutes after it. Always keyed by the short id ([shortId] of a session id).
     */
    private val touched = ConcurrentHashMap<String, Long>()
    private val poller: ScheduledFuture<*>
    private var closing = false
    private var lastKinds: Map<String, Status>? = null

    /**
     * Sessions run by our tabs: how far their conversation file was when the user last looked at the tab.
     * Idle with a newer file means a turn ended that nobody has seen: the session waits for you.
     * (Polling `busy` would miss turns shorter than the poll.)
     */
    private val seenMtime = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pendingInput = HashMap<String, (SessionView) -> Unit>()
    /** Tabs that run `claude` themselves (background off). */
    private val direct = DirectTabs()

    /** Optimistic state and fresh tab-run sessions, shown over [agents]. EDT only. */
    private val overlay = SessionOverlay()
    private val starting get() = overlay.starting
    private val hidden get() = overlay.hidden
    private val forced get() = overlay.forced
    private val directNew get() = overlay.fresh

    private val refreshLock = Any()
    /** `claude agents` answered at least once */
    @Volatile private var listed = false
    /**
     * The tabs of the last run are restored. Until then auto-stop waits (it would stop the sessions about to be
     * restored) and the saved tab list is not rewritten.
     */
    @Volatile private var restored = false
    /** restoreTabs is running: open() does not ask questions */
    private var restoring = false

    /** short ids auto-stop is stopping right now: not picked again by the next refresh */
    private val stopping = ConcurrentHashMap.newKeySet<String>()

    /** Guards writes to [agents] and [seenMtime]: the poller and the EDT ([seen]) both write them. Held briefly. */
    private val agentsLock = Any()

    /** Every conversation: background sessions and saved transcripts, from all directories. */
    @Volatile
    var agents: List<Agent> = emptyList()
        private set

    init {
        val bus = project.messageBus.connect(this)
        bus.subscribe(ProjectCloseListener.TOPIC, object : ProjectCloseListener {
            override fun projectClosing(project: Project) {
                if (project == this@SessionManager.project) closing = true
            }
        })
        bus.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun selectionChanged(event: com.intellij.openapi.fileEditor.FileEditorManagerEvent) {
                (event.newFile as? SessionFile)?.let { seen(it.id) }
            }

            override fun fileClosed(source: FileEditorManager, file: VirtualFile) {
                if (file is SessionFile && !closing && opened[file.id]?.file === file) {
                    opened.remove(file.id)
                    forgetDirect(file.id)
                    touched[file.id] = System.currentTimeMillis()
                    changed()
                }
            }
        })
        // the tool window shown again with a session tab selected: that session has been seen
        bus.subscribe(com.intellij.openapi.wm.ex.ToolWindowManagerListener.TOPIC, object : com.intellij.openapi.wm.ex.ToolWindowManagerListener {
            override fun stateChanged(toolWindowManager: com.intellij.openapi.wm.ToolWindowManager) {
                opened.keys.filter { isFocused(it) }.forEach { seen(it) }
            }
        })
        poller = AppExecutorUtil.getAppScheduledExecutorService()
            .scheduleWithFixedDelay({ refreshNow() }, 0, 3, TimeUnit.SECONDS)
    }

    override fun dispose() {
        poller.cancel(false)
    }

    fun addListener(parent: Disposable, l: () -> Unit) {
        listeners += l
        Disposer.register(parent) { listeners -= l }
    }

    /** Store or open-tab change: repaint everything. EDT. */
    fun changed() {
        openIds = opened.keys.toSet()
        if (!closing) rememberTabs()
        updateBadge()
        if (!closing) updateTabIcons()
        listeners.forEach { it() }
    }

    fun isInProject(a: Agent): Boolean {
        val base = project.basePath ?: return false
        return FileUtil.isAncestor(base, a.cwd, false)
    }

    // ---- refresh ------------------------------------------------------------------------------

    /** One refresh at a time (poller, actions, startup): no double auto-stop, no older list over a newer one. */
    fun refreshNow() = synchronized(refreshLock) { refreshLocked() }

    private fun refreshLocked() {
        if (project.isDisposed) return
        val snap = try {
            ClaudeCli.list()
        } catch (e: Exception) {
            null
        } ?: return
        val transcripts = runCatching { SessionCatalog.scan() }.getOrDefault(emptyList())
        val bySid = transcripts.associateBy { it.sessionId }
        val parked = store.state.parkedWaiting.toSet()
        val branches = HashMap<String, String?>()
        fun branch(cwd: String) = branches.getOrPut(cwd) { SessionCatalog.branch(cwd) }

        val result = ArrayList<Agent>()
        val backgroundSids = HashSet<String>()
        val ours = direct.sessionIds
        // a tab-run `claude` only says busy / idle / waiting (a question open): a turn that ended counts as waiting
        fun localWaiting(sid: String): Boolean {
            val i = snap.interactive[sid]
            val mtime = bySid[sid]?.mtime ?: 0L
            val seen = seenMtime.getOrPut(sid) { mtime } // first sighting (a tab just opened): nothing new yet
            return SessionRules.localWaiting(i, mtime, seen)
        }
        for (b in snap.background) {
            backgroundSids += b.sessionId
            val t = bySid[b.sessionId]
            val mine = b.sessionId in ours
            result += b.copy(
                elsewherePid = if (mine) null else b.elsewherePid,
                localBusy = if (mine) snap.interactive[b.sessionId]?.busy ?: false else null,
                localWaiting = mine && localWaiting(b.sessionId),
                // an unnamed background session reports its own short id as the name
                title = b.name.takeUnless { it.isBlank() || it == b.id }
                    ?: t?.title ?: ("New session · " + time(b.startedAt)),
                lastActivity = maxOf(t?.mtime ?: 0L, b.startedAt),
                branch = branch(b.cwd),
                fresh = t == null,
                parked = b.sessionId in parked,
            )
        }
        for (t in transcripts) {
            if (t.sessionId in backgroundSids) continue
            val other = snap.interactive[t.sessionId]
            val mine = t.sessionId in ours
            result += Agent(
                id = t.sessionId.take(8), sessionId = t.sessionId, name = "", cwd = t.cwd,
                state = "", status = "", startedAt = t.mtime, background = false,
                localBusy = if (mine) other?.busy ?: false else null,
                localWaiting = mine && localWaiting(t.sessionId),
                elsewherePid = if (mine) null else other?.pid ?: other?.let { -1 }, elsewhereBusy = other?.busy == true,
                elsewhereInAir = other?.inAir == true,
                title = t.title ?: ("Conversation · " + time(t.mtime)),
                lastActivity = t.mtime, branch = branch(t.cwd),
            )
        }
        autoStop(result)
        // [seen] may have run on the EDT while this list was built: judge "waiting" again with its latest marks
        val changed: Boolean
        synchronized(agentsLock) {
            val fresh = result.map { if (it.localBusy != null) it.copy(localWaiting = localWaiting(it.sessionId)) else it }
            changed = fresh != agents
            agents = fresh
        }
        if (changed) ApplicationManager.getApplication().invokeLater({ onAgentsChanged() }, project.disposed)
        if (!listed) { // the first list we got: now the saved tabs can be told apart and restored
            listed = true
            ApplicationManager.getApplication().invokeLater({ restoreTabs() }, project.disposed)
        }
    }

    private fun time(ms: Long) = SimpleDateFormat("dd.MM HH:mm").format(Date(ms))

    fun refreshAsync() {
        ApplicationManager.getApplication().executeOnPooledThread { refreshNow() }
    }

    private fun onAgentsChanged() {
        overlay.dropListed(agents)
        migrateAndClean()
        opened.keys.filter { isFocused(it) }.forEach { seen(it, update = false) }
        notifyTransitions()
        updateTabIcons()
        for ((id, o) in opened) {
            val t = title(id)
            o.content?.let { if (it.displayName != t) it.displayName = t }
            o.file?.let {
                if (it.lastTitle != t) {
                    it.lastTitle = t
                    FileEditorManagerEx.getInstanceEx(project).updateFilePresentation(it)
                }
            }
        }
        updateBadge()
        listeners.forEach { it() }
    }

    /** Old state used short ids as keys; also drop labels of conversations that no longer exist. */
    private fun migrateAndClean() {
        val s = store.state
        val byShort = agents.associateBy { it.id }
        for ((k, v) in s.folderOf.entries.toList()) {
            byShort[k]?.let { s.folderOf.remove(k); s.folderOf[it.sessionId] = v }
        }
        if (s.collapsed.isNotEmpty()) { // pre-0.3 expansion state
            s.collapsed.forEach { s.expanded.putIfAbsent("folder:$it", false) }
            s.collapsed.clear()
        }
        val alive = agents.map { it.sessionId }.toSet()
        if (alive.isEmpty()) return // a failed scan must not wipe the labels
        // a session created a moment ago may not be listed by `claude agents` yet: keep its folder
        val now = System.currentTimeMillis()
        val pendingSids = directNew.values.mapTo(HashSet()) { it.sessionId }
        s.folderOf.keys.retainAll {
            it in alive || it in starting || shortId(it) in starting || it in pendingSids || now - (touched[shortId(it)] ?: 0L) < 10 * 60_000L
        }
        s.archived.retainAll(alive)
        s.parkedWaiting.retainAll(alive)
    }

    // ---- auto-stop ----------------------------------------------------------------------------------

    /**
     * Stops live background sessions that nobody looks at and that did nothing for N minutes.
     * Decided during the refresh; the `claude stop` calls run on their own thread, so the list never waits for them.
     */
    private fun autoStop(list: List<Agent>) {
        if (!restored) return
        val minutes = AUTO_STOP_MINUTES
        val idle = SessionRules.idleToStop(list, openIds, touched, System.currentTimeMillis(), minutes)
            .filter { stopping.add(it.id) }
        if (idle.isEmpty()) return
        ApplicationManager.getApplication().executeOnPooledThread {
            val stopped = try {
                idle.filter { runCatching { ClaudeCli.stop(it.id).exitCode == 0 }.getOrDefault(false) }
            } finally {
                idle.forEach { stopping.remove(it.id) }
            }
            if (stopped.isNotEmpty()) reportAutoStop(stopped, minutes)
        }
    }

    private fun reportAutoStop(stopped: List<Agent>, minutes: Int) {
        ApplicationManager.getApplication().invokeLater({
            stopped.filter { it.kind == Status.WAITING }.forEach { store.state.parkedWaiting.add(it.sessionId) }
            val names = stopped.joinToString(", ") { "\"${it.title}\"" }
            NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
                .createNotification(
                    "Stopped ${stopped.size} idle session" + (if (stopped.size > 1) "s" else ""),
                    "$names — idle for $minutes min. Opening one wakes it up.",
                    NotificationType.INFORMATION,
                )
                .addAction(NotificationAction.createSimpleExpiring("Undo") { wake(stopped) })
                .notify(project)
            refreshAsync()
        }, project.disposed)
    }

    private fun wake(list: List<Agent>) = inBackground(
        call = {
            for (a in list) {
                touched[a.id] = System.currentTimeMillis()
                runCatching { ClaudeCli.resumeInBackground(a.cwd, a.sessionId) }
            }
        },
        onSuccess = { list.forEach { store.state.parkedWaiting.remove(it.sessionId) } },
        onFailure = {},
    )

    // ---- signals ------------------------------------------------------------------------------------

    /** The user looks at a session's tab: an ended turn of a tab-run `claude` no longer waits for them. */
    fun seen(id: String, update: Boolean = true) {
        val a = agent(id) ?: return
        val sid = a.sessionId
        synchronized(agentsLock) {
            if (!seenMtime.containsKey(sid)) return
            seenMtime[sid] = maxOf(seenMtime[sid] ?: 0L, a.lastActivity, System.currentTimeMillis())
            if (!a.localWaiting) return // (a question still open shows again on the next refresh)
            agents = agents.map { if (it.sessionId == sid) it.copy(localWaiting = false) else it }
        }
        if (update) {
            lastKinds = lastKinds?.plus(sid to Status.IDLE)
            updateTabIcons()
            changed()
        }
    }

    /** A balloon when a session starts waiting for you, unless you are looking at it. */
    private fun notifyTransitions() {
        val now = agents.associate { it.sessionId to it.kind }
        val before = lastKinds
        lastKinds = now
        val quiet = { a: Agent -> isFocused(a.id) || store.isArchived(a.sessionId) }
        for (a in SessionRules.newlyWaiting(before, agents, quiet)) {
            NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
                .createNotification(a.title, "Waiting for you", NotificationType.INFORMATION)
                .setIcon(CLAUDE_ICON)
                .addAction(NotificationAction.createSimpleExpiring("Open") { open(a.id) })
                .notify(project)
            // also a Windows / macOS notification, seen when the IDE is in the background
            com.intellij.ui.SystemNotifications.getInstance().notify("Agent Shop", a.title, "Waiting for you")
        }
    }

    private fun isFocused(id: String): Boolean {
        val o = opened[id] ?: return false
        o.content?.let { c ->
            val tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return false
            return tw.isVisible && tw.contentManager.selectedContent === c
        }
        o.file?.let { f -> return FileEditorManager.getInstance(project).selectedFiles.contains(f) }
        return false
    }

    /** The icon of a session's tab: waiting for you, running (or starting), else the Claude icon. */
    fun tabIcon(id: String): javax.swing.Icon = when (if (id in starting) Status.STARTING else agent(id)?.kind) {
        Status.WAITING -> statusIcon(Status.WAITING)
        Status.RUNNING, Status.STARTING -> statusIcon(Status.RUNNING)
        else -> CLAUDE_ICON
    }

    /** id -> the icon its editor tab shows, so the editor tabs are refreshed only when one changes */
    private val editorTabIcons = HashMap<String, javax.swing.Icon>()

    /** Puts the status on the session tabs: tool window tabs and editor tabs. EDT. */
    private fun updateTabIcons() {
        var editorChanged = false
        for ((id, o) in opened) {
            val icon = tabIcon(id)
            o.content?.let { if (it.icon !== icon) it.icon = icon }
            if (o.file != null && editorTabIcons.put(id, icon) !== icon) editorChanged = true
        }
        editorTabIcons.keys.retainAll(opened.keys)
        if (editorChanged) FileEditorManagerEx.getInstanceEx(project).refreshIcons()
    }

    private fun updateBadge() {
        val tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
        tw.setIcon(if (waitingCount() > 0) BadgeIcon(TOOL_WINDOW_ICON, WAITING_COLOR) else TOOL_WINDOW_ICON)
    }

    fun active(): List<Agent> = agents.filter { !store.isArchived(it.sessionId) }
    fun waitingCount() = active().count { it.kind == Status.WAITING }

    /** [agents] with the optimistic state on top: starting placeholders first, deleted ones gone, stopped ones stopped. */
    fun visibleAgents(): List<Agent> = overlay.apply(agents)

    fun agent(id: String) = overlay.find(agents, id)

    fun title(id: String): String = agent(id)?.title ?: id

    fun isStarting(id: String) = id in starting

    // ---- create / stop / delete / archive / folders -------------------------------------------------

    /**
     * Optimistic: the tab and a "starting…" row appear at once, the terminal attaches when `claude --bg` answers.
     * On failure the row and the tab go away and an error balloon offers Retry.
     */
    fun createSession(name: String?, cwd: String, folderId: String?, worktree: String? = null) {
        if (!store.state.attach) return createDirect(name, cwd, folderId, worktree)
        val key = overlay.newKey()
        starting[key] = Agent(
            id = key, sessionId = key, name = name ?: "", cwd = cwd, state = "", status = "",
            startedAt = System.currentTimeMillis(), title = name ?: "New session", override = Status.STARTING,
        )
        if (folderId != null) store.state.folderOf[key] = folderId
        openStarting(key, store.state.openInEditor, cwd)
        inBackground(
            call = { ClaudeCli.create(cwd, name, worktree).also { touched[it] = System.currentTimeMillis() } },
            onSuccess = { id ->
                starting.remove(key)
                store.state.folderOf.remove(key)
                val sessionId = agent(id)?.sessionId ?: id
                if (folderId != null) store.state.folderOf[sessionId] = folderId
                attachStarted(key, id, cwd)
            },
            onFailure = { error ->
                starting.remove(key)
                store.state.folderOf.remove(key)
                close(key)
                notifyError("Couldn't start a session", error, retry = { createSession(name, cwd, folderId, worktree) })
            },
        )
    }

    /** Attach off: the tab runs a new `claude` itself, under a session id chosen here. */
    private fun createDirect(name: String?, cwd: String, folderId: String?, worktree: String?) {
        val sessionId = UUID.randomUUID().toString()
        val id = sessionId.take(8)
        val cmd = mutableListOf(ClaudeCli.exe, "--session-id", sessionId)
        if (!name.isNullOrBlank()) cmd += listOf("-n", name.trim())
        if (worktree != null) {
            cmd += "-w"
            if (worktree.isNotBlank()) cmd += worktree.trim()
        }
        directNew[id] = Agent(
            id = id, sessionId = sessionId, name = name ?: "", cwd = cwd, state = "", status = "",
            startedAt = System.currentTimeMillis(), background = false, title = name ?: "New session", localBusy = false,
        )
        touched[id] = System.currentTimeMillis()
        if (folderId != null) store.state.folderOf[sessionId] = folderId
        openDirect(id, sessionId, cwd, cmd, store.state.openInEditor)
    }

    /** A tab that runs [cmd] (a `claude` of its own) for the session [id]. */
    private fun openDirect(id: String, sessionId: String, cwd: String, cmd: List<String>, inEditor: Boolean) {
        direct.put(id, sessionId, cmd)
        touched[id] = System.currentTimeMillis()
        if (inEditor) openInEditor(id, cwd) else openInToolWindow(id, cwd)
        changed()
    }

    /** A tab of ours closed: a `claude` it ran itself ends with it. */
    private fun forgetDirect(id: String) {
        val sid = direct.remove(id) ?: return
        synchronized(agentsLock) { seenMtime -= sid }
        directNew.remove(id)
        refreshAsync()
    }

    /**
     * Attach off: continues the conversation with `claude --resume` in the tab itself.
     * A live background session of it is stopped first (two processes cannot share a conversation).
     */
    private fun openResumed(a: Agent, inEditor: Boolean) {
        val cmd = listOf(ClaudeCli.exe, "--resume", a.sessionId)
        if (!(a.background && a.live)) return openDirect(a.id, a.sessionId, a.cwd, cmd, inEditor)
        if (a.kind == Status.RUNNING) {
            // stopping it would end the turn Claude is working on: ask (on restore just attach, no questions)
            if (restoring) return openAttached(a.id, a.cwd, inEditor)
            val choice = Messages.showDialog(
                project,
                "Claude is working in \"${a.title}\" in the background. To run it in this tab, the background " +
                    "session has to stop, and the current turn ends.",
                "Session Is Working",
                arrayOf("Stop and Open Here", "Attach Instead", "Cancel"), 1, Messages.getQuestionIcon(),
            )
            when (choice) {
                0 -> {}
                1 -> return openAttached(a.id, a.cwd, inEditor)
                else -> return
            }
        }
        starting[a.id] = a
        openStarting(a.id, inEditor, a.cwd)
        inBackground(
            call = { ClaudeCli.stop(a.id).let { if (it.exitCode != 0) error(it.stderr.ifBlank { it.stdout }) } },
            onSuccess = {
                starting.remove(a.id)
                val o = opened[a.id] ?: return@inBackground
                direct.put(a.id, a.sessionId, cmd)
                o.host?.attach(a.id, a.cwd, cmd)?.let { v -> pendingInput.remove(a.id)?.invoke(v) }
            },
            onFailure = { error ->
                starting.remove(a.id)
                close(a.id)
                notifyError("Couldn't move \"${a.title}\" out of the background", error, retry = { open(a.id, inEditor) })
            },
        )
    }

    /** Optimistic: shows as stopped at once; on failure the real state comes back with an error balloon. */
    fun stop(id: String) {
        val a = agent(id) ?: return
        forced[id] = Status.STOPPED
        changed()
        inBackground(
            call = { ClaudeCli.stop(id).let { if (it.exitCode != 0) error(it.stderr.ifBlank { it.stdout }) } },
            onSuccess = { forced.remove(id) },
            onFailure = { forced.remove(id); notifyError("Couldn't stop \"${a.title}\"", it) },
        )
    }

    /** Optimistic: the row and its tab go at once; on failure both come back with an error balloon. */
    fun delete(id: String) {
        val a = agent(id) ?: return
        val tab = opened[id]?.inEditor
        close(id)
        hidden += id
        changed()
        inBackground(
            call = { ClaudeCli.remove(id).let { if (it.exitCode != 0) error(it.stderr.ifBlank { it.stdout }) } },
            onSuccess = { hidden.remove(id) },
            onFailure = {
                hidden.remove(id)
                if (tab != null) open(id, tab)
                notifyError("Couldn't delete \"${a.title}\"", it)
            },
        )
    }

    /** Runs [call] on a pooled thread, refreshes the list, then reports back on the EDT. */
    private fun <T> inBackground(call: () -> T, onSuccess: (T) -> Unit, onFailure: (Throwable) -> Unit) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val result = runCatching(call)
            refreshNow()
            ApplicationManager.getApplication().invokeLater({
                result.fold(onSuccess, onFailure)
                changed()
            }, project.disposed)
        }
    }

    fun setArchived(a: Agent, archived: Boolean) {
        store.state.archived.remove(a.sessionId)
        if (archived) store.state.archived.add(a.sessionId)
        changed()
    }

    fun moveToFolder(a: Agent, folderId: String?) {
        if (folderId == null) store.state.folderOf.remove(a.sessionId) else store.state.folderOf[a.sessionId] = folderId
        changed()
    }

    fun addFolder(name: String, parentId: String?): FolderEntry {
        val f = FolderEntry().apply { id = UUID.randomUUID().toString(); this.name = name; this.parentId = parentId ?: "" }
        store.state.folders.add(f)
        changed()
        return f
    }

    /** Drag and drop between folders: [f] goes into [parentId] (null = top level) before [beforeId] (null = last). */
    fun placeFolder(f: FolderEntry, parentId: String?, beforeId: String?) {
        if (store.placeFolder(f.id, parentId ?: "", beforeId)) changed()
    }

    fun moveFolder(f: FolderEntry, parentId: String?) {
        if (parentId != null && store.isInside(parentId, f.id)) return
        f.parentId = parentId ?: ""
        changed()
    }

    /** Removes the folder; its subfolders and sessions move up one level. */
    fun deleteFolder(f: FolderEntry) {
        val s = store.state
        s.folders.filter { it.parentId == f.id }.forEach { it.parentId = f.parentId }
        for ((k, v) in s.folderOf.entries.toList()) if (v == f.id) {
            if (f.parentId.isEmpty()) s.folderOf.remove(k) else s.folderOf[k] = f.parentId
        }
        s.folders.remove(f)
        changed()
    }

    // ---- open / close / move ----------------------------------------------------------------------

    fun isOpen(id: String) = opened.containsKey(id)

    fun isInEditor(id: String) = opened[id]?.inEditor == true

    /**
     * Opens a conversation as a tab. Everything runs as a background session:
     * a saved conversation is first continued with `claude --bg --resume`, then attached.
     */
    /**
     * [where]: null = wherever it already is (just focus it), or the default place for a new tab;
     * true / false = in the editor / in the tool window, moving it there if it is open elsewhere.
     */
    fun open(id: String, where: Boolean? = null, cwd: String? = null) {
        opened[id]?.let { if (where == null || it.inEditor == where) return focus(it) }
        // not open: where it was last time, else the default place
        val inEditor = where ?: store.state.placeOf[id] ?: store.state.openInEditor
        if (!id.startsWith(SessionOverlay.STARTING_PREFIX)) store.state.placeOf[id] = inEditor
        if (id in starting) { // the CLI has not answered yet: show (or reopen) its "Starting…" tab
            opened[id]?.let { focus(it) } ?: openStarting(id, inEditor, agent(id)?.cwd ?: cwd ?: project.basePath ?: return)
            return
        }
        val a = agent(id)
        if (a != null && !isOpen(id)) {
            if (a.openElsewhere) {
                NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
                    .createNotification(
                        "\"${a.title}\" is open " + if (a.elsewhereInAir) "in Air" else "in another terminal",
                        (if (a.elsewhereInAir) "Air" else "A plain claude process") +
                            (a.elsewherePid?.takeIf { it > 0 }?.let { " (pid $it)" } ?: "") +
                            " has this conversation. Close it there, then open it here.",
                        NotificationType.WARNING,
                    ).notify(project)
                return
            }
            store.state.parkedWaiting.remove(a.sessionId)
            if (!store.state.attach) return openResumed(a, inEditor)
            if (!a.background) return resumeThenOpen(a, inEditor)
        }
        val dir = a?.cwd ?: cwd ?: project.basePath ?: return
        opened[id]?.let {
            if (it.inEditor == inEditor) return focus(it)
            if (id in direct) return restartDirect(id, inEditor)
            close(id)
        }
        openAttached(id, dir, inEditor)
    }

    /** A tab that runs `claude attach <id>`. */
    private fun openAttached(id: String, dir: String, inEditor: Boolean) {
        touched[id] = System.currentTimeMillis()
        if (inEditor) openInEditor(id, dir) else openInToolWindow(id, dir)
        changed()
    }

    /**
     * Moves or restarts a tab that runs `claude` itself: the old process ends with its tab, the new tab continues
     * the conversation with `claude --resume`. A new session nobody typed into has nothing to resume: its own
     * command runs again (its session id is still unused).
     */
    private fun restartDirect(id: String, inEditor: Boolean) {
        val sid = direct.sessionId(id) ?: return
        val fresh = directNew[id]
        val cmd = if (fresh != null) direct.command(id) ?: return else listOf(ClaudeCli.exe, "--resume", sid)
        val dir = agent(id)?.cwd ?: opened[id]?.file?.cwd ?: project.basePath ?: return
        close(id)
        if (fresh != null) directNew[id] = fresh
        openDirect(id, sid, dir, cmd, inEditor)
    }

    /** Optimistic: the tab opens at once while `claude --bg --resume` wakes the conversation up. */
    private fun resumeThenOpen(a: Agent, inEditor: Boolean) {
        if (a.id in starting) {
            opened[a.id]?.let { focus(it) }
            return
        }
        starting[a.id] = a
        openStarting(a.id, inEditor, a.cwd)
        inBackground(
            call = { ClaudeCli.resumeInBackground(a.cwd, a.sessionId).also { touched[it] = System.currentTimeMillis() } },
            onSuccess = { id ->
                starting.remove(a.id)
                attachStarted(a.id, id, a.cwd)
            },
            onFailure = { error ->
                starting.remove(a.id)
                close(a.id)
                notifyError("Couldn't open \"${a.title}\"", error, retry = { open(a.id, inEditor) })
            },
        )
    }

    /** A tab for a session that does not exist yet: "Starting…" until [attachStarted]. */
    private fun openStarting(key: String, inEditor: Boolean, cwd: String) {
        if (inEditor) openInEditor(key, cwd) else openInToolWindow(key, cwd)
        changed()
    }

    /** The CLI answered: the tab opened under [key] now shows the session [id]. The tab may be closed by now. */
    private fun attachStarted(key: String, id: String, cwd: String) {
        val o = opened.remove(key) ?: return
        if (opened.containsKey(id)) { // already open in another tab: keep that one
            o.content?.let { it.manager?.removeContent(it, true) }
            o.file?.let { FileEditorManager.getInstance(project).closeFile(it) }
            return
        }
        opened[id] = o
        o.content?.putUserData(SESSION_ID, id)
        o.file?.id = id
        o.host?.attach(id, cwd)?.let { v -> pendingInput.remove(id)?.invoke(v) }
        o.content?.displayName = title(id)
        o.file?.let {
            it.lastTitle = title(id)
            FileEditorManagerEx.getInstanceEx(project).updateFilePresentation(it)
        }
    }

    private fun startingText(key: String, cwd: String): String =
        when {
            key.startsWith(SessionOverlay.STARTING_PREFIX) -> "Starting Claude in $cwd…"
            !store.state.attach -> "Moving \"${title(key)}\" out of the background…"
            else -> "Waking up \"${title(key)}\"…"
        }

    fun move(id: String, toEditor: Boolean) = open(id, where = toEditor)

    fun reattach(id: String) {
        val o = opened[id] ?: return
        if (id in direct) return restartDirect(id, o.inEditor)
        if (id in starting) return
        // a new attach client for the same background session, whatever "Run Sessions in Background" says now
        val dir = agent(id)?.cwd ?: o.file?.cwd ?: project.basePath ?: return
        close(id)
        openAttached(id, dir, o.inEditor)
    }

    fun close(id: String) {
        val o = opened.remove(id) ?: return
        forgetDirect(id)
        touched[id] = System.currentTimeMillis()
        o.content?.let { it.manager?.removeContent(it, true) }
        o.file?.let { FileEditorManager.getInstance(project).closeFile(it) }
        changed()
    }

    private fun openInToolWindow(id: String, cwd: String) {
        val tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
        val disposable = Disposer.newDisposable("claude session $id")
        val host = SessionHost(project, disposable)
        if (id in starting) host.showStarting(startingText(id, cwd)) else host.attach(id, cwd, direct.command(id))
        val content = ContentFactory.getInstance().createContent(host, title(id), false).apply {
            isCloseable = true
            setDisposer(disposable)
            setPreferredFocusedComponent { host.focusTarget }
            putUserData(SESSION_ID, id)
            putUserData(com.intellij.openapi.wm.ToolWindow.SHOW_CONTENT_ICON, true) // the status shows on the tab
            icon = tabIcon(id)
        }
        tw.contentManager.addContent(content)
        opened[id] = Opened(host, content, null)
        tw.contentManager.setSelectedContent(content, true)
        tw.activate(null)
    }

    private fun openInEditor(id: String, cwd: String) {
        val file = SessionFile(id, cwd).also { it.lastTitle = title(id) }
        opened[id] = Opened(null, null, file)
        FileEditorManager.getInstance(project).openFile(file, true)
    }

    private fun focus(o: Opened) {
        o.content?.let { c ->
            val tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
            tw.contentManager.setSelectedContent(c, true)
            tw.activate(null)
        }
        o.file?.let { FileEditorManager.getInstance(project).openFile(it, true) }
    }

    /** Called by the editor when it builds the terminal for a [SessionFile]. */
    internal fun editorCreated(file: SessionFile, host: SessionHost) {
        val o = opened[file.id]
        if (o?.file === file) opened[file.id] = Opened(host, null, file)
        if (file.id in starting) {
            host.showStarting(startingText(file.id, file.cwd))
        } else {
            val view = host.attach(file.id, file.cwd, direct.command(file.id))
            pendingInput.remove(file.id)?.invoke(view)
        }
    }

    /** Tool window content listener: a closed session tab detaches, the session keeps running. */
    val contentListener = object : ContentManagerListener {
        override fun selectionChanged(event: ContentManagerEvent) {
            if (event.operation == ContentManagerEvent.ContentOperation.add) event.content.getUserData(SESSION_ID)?.let { seen(it) }
        }

        override fun contentRemoved(event: ContentManagerEvent) {
            val id = event.content.getUserData(SESSION_ID) ?: return
            if (!closing && opened[id]?.content === event.content) {
                opened.remove(id)
                forgetDirect(id)
                touched[id] = System.currentTimeMillis()
                changed()
            }
        }
    }

    private fun rememberTabs() {
        if (!restored) return // keep the last run's list until it is restored
        // a direct session nobody typed into has no transcript: nothing to reopen
        store.state.openTabs = opened.filterKeys { it !in starting && it !in directNew }.map { (id, o) ->
            OpenTab().apply {
                this.id = id
                this.inEditor = o.inEditor
                this.cwd = agent(id)?.cwd ?: o.file?.cwd ?: ""
            }
        }.toMutableList()
    }

    /** Reopens the tabs of the last run, once `claude agents` has answered. EDT. */
    private fun restoreTabs() {
        if (restored) return
        restoring = true
        try {
            // a session that no longer exists is skipped: `claude attach` would only show an error
            for (t in store.state.openTabs.toList()) if (agent(t.id) != null) open(t.id, t.inEditor, t.cwd.ifBlank { null })
        } finally {
            restoring = false
            restored = true
        }
        changed()
    }

    // ---- rename -------------------------------------------------------------------------------------

    /** Renames via Claude Code's own `/rename`, so the CLI, `/resume` and this UI agree. */
    fun renameInteractive(id: String) {
        val newName = Messages.showInputDialog(project, "Session name:", "Rename Claude Session", null, title(id), null)
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!isOpen(id)) open(id)
        val o = opened[id]
        val send = { v: SessionView -> v.type("/rename $newName\r") }
        when {
            o?.view != null -> send(o.view!!)
            o != null -> pendingInput[id] = send
            else -> notifyError("Open the session first, then rename it.") // saved conversation still waking up
        }
        AppExecutorUtil.getAppScheduledExecutorService().schedule({ refreshNow() }, 1500, TimeUnit.MILLISECONDS)
    }

    fun notifyError(text: String) {
        NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
            .createNotification(text, NotificationType.ERROR).notify(project)
    }

    /** The error balloon after a rolled-back optimistic action. */
    private fun notifyError(title: String, error: Throwable, retry: (() -> Unit)? = null) {
        val text = error.message?.trim().orEmpty().ifEmpty { error.javaClass.simpleName }
        val n = NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
            .createNotification(title, text, NotificationType.ERROR)
        if (retry != null) n.addAction(NotificationAction.createSimpleExpiring("Retry", retry))
        n.notify(project)
    }

    companion object {
        val SESSION_ID: Key<String> = Key.create("tinyagentshop.session.id")
        fun get(project: Project): SessionManager = project.service()
    }
}
