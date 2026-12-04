package tinyagentshop

import com.intellij.openapi.util.io.FileUtil

/** One row of the session list. [tag]: where it lives, when that is not obvious from its group. */
class LayoutRow(val agent: Agent, val tag: String?)

/**
 * A group of the session list: a user folder ([folder] set) or a directory section.
 * [members]: every session inside, subfolders included (counts and the summary of a closed group).
 * A closed group has no [subgroups] and no [rows]. [more]: null = no "Show more" row, 0 = "Show less", N = "Show N more".
 */
class LayoutGroup(
    val key: String,
    val folder: FolderEntry?,
    val label: String,
    val tip: String?,
    val cwd: String?,
    val members: List<Agent>,
    val open: Boolean,
    val subgroups: List<LayoutGroup>,
    val rows: List<LayoutRow>,
    val more: Int?,
)

/**
 * The shape of the session list, as in the Claude app: user folders first, then this project's sessions in no
 * folder, then one section per other directory (by name), Claude's temporary directories last.
 * No Swing here: the panel turns the groups into tree nodes.
 */
class ListLayout(
    private val store: SessionStore,
    private val basePath: String?,
    /** group key -> how many sessions past [GROUP_LIMIT] the user opened with "Show more" */
    private val extra: Map<String, Int> = emptyMap(),
    /** sessionIds listed even when archived and hidden (just archived: shown for a moment) */
    private val keep: Set<String> = emptySet(),
    private val tmpDir: String? = System.getProperty("java.io.tmpdir"),
    private val home: String = System.getProperty("user.home"),
    /**
     * Search text, "" = none. Then only sessions whose title has it are listed, plus every session of a folder or
     * section whose name has it; groups with nothing found are left out, the rest are open and not shortened.
     */
    query: String = "",
) {
    private val q = query.trim()
    private val searching = q.isNotEmpty()

    /** [text] has the search text (ignoring case). */
    private fun hit(text: String) = text.contains(q, ignoreCase = true)
    /** [agents]: every session to list; archived ones are dropped unless the list shows them. */
    fun build(agents: List<Agent>): List<LayoutGroup> {
        val visible = agents.filter { store.state.showArchived || !store.isArchived(it.sessionId) || it.sessionId in keep }
        val groups = ArrayList<LayoutGroup>()
        groups += folders("", visible)
        val loose = visible.filter { store.folderOf(it.sessionId) == null }
        val (mine, others) = loose.partition { isInProject(it) }
        if (mine.isNotEmpty() && basePath != null) {
            groups += listOfNotNull(section(PROJECT_KEY, shortDir(basePath),
                "${dirLabel(basePath)}: this project, sessions in no folder", basePath, mine, default = true))
        }
        // Claude's temporary directories all look alike: one section for them (last).
        // By name, not by activity: sections must not swap places under the mouse.
        others.groupBy { if (isTemp(it.cwd)) TEMP_KEY else it.cwd }.entries
            .sortedWith(compareBy({ it.key == TEMP_KEY }, { shortDir(it.key).lowercase() }))
            .forEach { (cwd, list) ->
                groups += listOfNotNull(if (cwd == TEMP_KEY) {
                    section("dir:$cwd", "Temporary directories", "Claude's temporary directories", null, list,
                        default = false, tag = { dirLabel(it.cwd) })
                } else {
                    section("dir:$cwd", shortDir(cwd), dirLabel(cwd), cwd, list, default = false)
                })
            }
        return groups
    }

    /** Folders in the user's order: subfolders first, then the folder's own sessions (from any directory). */
    private fun folders(parentId: String, visible: List<Agent>): List<LayoutGroup> =
        store.state.folders.filter { it.parentId == parentId }.mapNotNull { f ->
            val key = "folder:${f.id}"
            val named = searching && hit(f.name)
            val all = visible.filter { a -> store.folderOf(a.sessionId)?.let { store.isInside(it.id, f.id) } == true }
            val inside = if (searching && !named) all.filter { hit(it.title) } else all
            val subfolders = folders(f.id, visible)
            if (searching && !named && inside.isEmpty() && subfolders.isEmpty()) return@mapNotNull null
            val open = searching || isOpen(key, true)
            val own = if (open) inside.filter { store.folderOf(it.sessionId)?.id == f.id } else emptyList()
            val (rows, more) = limited(key, own) { if (isInProject(it)) null else dirLabel(it.cwd) }
            LayoutGroup(key, f, f.name, null, null, inside, open,
                if (open) subfolders else emptyList(), rows, if (open) more else null)
        }

    private fun section(
        key: String, label: String, tip: String?, cwd: String?, list: List<Agent>, default: Boolean,
        tag: (Agent) -> String? = { null },
    ): LayoutGroup? {
        val found = if (searching && !hit(label)) list.filter { hit(it.title) } else list
        if (found.isEmpty()) return null
        val open = searching || isOpen(key, default)
        val (rows, more) = if (open) limited(key, found, tag) else emptyList<LayoutRow>() to null
        return LayoutGroup(key, null, label, tip, cwd, found, open, emptyList(), rows, more)
    }

    /**
     * The most recently active [GROUP_LIMIT] sessions plus what "Show more" opened, then "Show more" while some
     * are left (N = how many), or "Show less" (0) once all of them are shown.
     */
    private fun limited(key: String, list: List<Agent>, tag: (Agent) -> String?): Pair<List<LayoutRow>, Int?> {
        val sorted = list.sortedByDescending { it.lastActivity }
        if (searching) return sorted.map { LayoutRow(it, tag(it)) } to null // everything found, no "Show more"
        val limit = GROUP_LIMIT + (extra[key] ?: 0)
        val rows = sorted.take(limit).map { LayoutRow(it, tag(it)) }
        val more = if (sorted.size > GROUP_LIMIT) maxOf(0, sorted.size - limit) else null
        return rows to more
    }

    /** Whether the user left the group [key] open; [default] until they toggle it. */
    private fun isOpen(key: String, default: Boolean) = store.state.expanded[key] ?: default

    fun isInProject(a: Agent): Boolean = basePath != null && FileUtil.isAncestor(basePath, a.cwd, false)

    fun isTemp(cwd: String): Boolean {
        val tmp = tempRoot ?: return false
        return FileUtil.isAncestor(tmp, FileUtil.toSystemIndependentName(cwd), false)
    }

    /**
     * The temp directory in its long form: Windows may give it as an 8.3 short name (C:/Users/STANIS~1/...)
     * while Claude Code reports directories with the full name, and the two would not match.
     */
    private val tempRoot: String? by lazy {
        val dir = tmpDir ?: return@lazy null
        val long = runCatching { java.io.File(dir).canonicalPath }.getOrDefault(dir)
        FileUtil.toSystemIndependentName(long).trimEnd('/')
    }

    /** The directory's own name; the full path is in the tooltip. */
    fun shortDir(cwd: String): String =
        FileUtil.toSystemIndependentName(cwd).trimEnd('/').substringAfterLast('/').ifEmpty { cwd }

    fun dirLabel(cwd: String): String =
        if (FileUtil.isAncestor(home, cwd, false)) "~" + cwd.substring(home.length) else cwd

    companion object {
        /** How many sessions a group shows before "Show N more". */
        const val GROUP_LIMIT = 5
        /** How many more sessions each "Show more" shows. */
        const val MORE_STEP = 20
        const val TEMP_KEY = "<temp>"
        const val PROJECT_KEY = "project"
    }
}
