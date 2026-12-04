package tinyagentshop

/** A session for tests: background, live and idle unless told otherwise. */
fun agent(
    sid: String,
    cwd: String = "C:\\Projects\\Core",
    lastActivity: Long = 0L,
    background: Boolean = true,
    live: Boolean = true,
    state: String = "idle",
    status: String = "",
) = Agent(
    id = sid.take(8), sessionId = sid, name = "", cwd = cwd, state = state, status = status, startedAt = 0L,
    background = background, live = live, lastActivity = lastActivity, title = sid,
)

fun folder(id: String, name: String = id, parent: String = "") = FolderEntry().apply {
    this.id = id
    this.name = name
    this.parentId = parent
}

/** A store holding [folders]; [inFolder]: sessionId -> folder id. */
fun store(folders: List<FolderEntry> = emptyList(), inFolder: Map<String, String> = emptyMap()) = SessionStore().apply {
    loadState(StoreState().also {
        it.folders = folders.toMutableList()
        it.folderOf = inFolder.toMutableMap()
    })
}
