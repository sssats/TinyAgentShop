package tinyagentshop

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

class FolderEntry {
    var id: String = ""
    var name: String = ""
    /** "" = top level */
    var parentId: String = ""
}

class OpenTab {
    var id: String = ""
    var cwd: String = ""
    var inEditor: Boolean = false
}

class StoreState {
    var folders: MutableList<FolderEntry> = mutableListOf()
    /** sessionId (full UUID) -> folder id */
    var folderOf: MutableMap<String, String> = mutableMapOf()
    /** archived sessionIds */
    var archived: MutableList<String> = mutableListOf()
    /** tabs to reopen on the next start */
    var openTabs: MutableList<OpenTab> = mutableListOf()
    /** where new sessions open: false = sidebar, true = editor */
    var openInEditor: Boolean = false
    /** list also shows archived sessions, in place, dimmed */
    var showArchived: Boolean = false
    /** session id -> where it was last open (true = editor), so it reopens in the same place */
    var placeOf: MutableMap<String, Boolean> = mutableMapOf()
    /** true: sessions run in the background and tabs attach to them; false: a tab runs `claude` itself */
    var attach: Boolean = true
    /** folder ids the user collapsed (pre-0.3 state; superseded by [expanded]) */
    var collapsed: MutableList<String> = mutableListOf()
    /** tree node key -> expanded, for nodes the user toggled */
    var expanded: MutableMap<String, Boolean> = mutableMapOf()
    /** sessionIds stopped by auto-stop while they were waiting for you: still shown as waiting */
    var parkedWaiting: MutableList<String> = mutableListOf()
}

/**
 * Per-project plugin state in `.idea/workspace.xml` (not committed), like Bookmarks.
 * Claude Code knows nothing about folders or the archive: they are labels kept here.
 */
@Service(Service.Level.PROJECT)
// The component keeps its pre-rename name, so folders made with 0.1/0.2 survive.
@State(name = "ClaudeSessions", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
class SessionStore : PersistentStateComponent<StoreState> {
    private var state = StoreState()

    override fun getState(): StoreState = state

    override fun loadState(s: StoreState) {
        state = s
    }

    fun folder(id: String?): FolderEntry? = id?.let { fid -> state.folders.find { it.id == fid } }

    /** Folder of a session, ignoring labels that point at a deleted folder. */
    fun folderOf(sessionId: String): FolderEntry? = folder(state.folderOf[sessionId])

    fun folderPath(id: String?): String {
        val parts = ArrayList<String>()
        var f = folder(id)
        while (f != null && parts.size < 20) {
            parts.add(0, f.name)
            f = folder(f.parentId)
        }
        return parts.joinToString(" / ")
    }

    /** true when [id] is [ancestor] or lies inside it */
    fun isInside(id: String?, ancestor: String): Boolean {
        var f = folder(id)
        var guard = 0
        while (f != null && guard++ < 50) {
            if (f.id == ancestor) return true
            f = folder(f.parentId)
        }
        return false
    }

    /**
     * Puts folder [id] into [parentId] ("" = top level), just before its sibling [beforeId], or after the last
     * folder there when [beforeId] is null or not a folder of that parent. Folders show in list order.
     * Refused (false) when [parentId] is the folder itself or inside it.
     */
    fun placeFolder(id: String, parentId: String, beforeId: String?): Boolean {
        val f = folder(id) ?: return false
        if (parentId.isNotEmpty() && isInside(parentId, id)) return false
        val list = state.folders
        list.remove(f)
        f.parentId = parentId
        val before = list.indexOfFirst { it.id == beforeId && it.parentId == parentId }
        val at = if (before >= 0) before else list.indexOfLast { it.parentId == parentId } + 1
        list.add(at, f)
        return true
    }

    fun isArchived(sessionId: String) = sessionId in state.archived

    companion object {
        fun get(project: Project): SessionStore = project.service()
    }
}
