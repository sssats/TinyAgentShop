package tinyagentshop

/**
 * Tabs that run `claude` themselves (Run Sessions in Background off): which command each runs and for which
 * conversation. Written on the EDT; [sessionIds] is read by the poller, since those processes are ours and not
 * "open elsewhere".
 */
class DirectTabs {
    private val commands = HashMap<String, List<String>>()
    private val sids = HashMap<String, String>()

    @Volatile
    var sessionIds: Set<String> = emptySet()
        private set

    /** The tab [id] runs [command] for the conversation [sessionId]. */
    fun put(id: String, sessionId: String, command: List<String>) {
        commands[id] = command
        sids[id] = sessionId
        sessionIds = sids.values.toSet()
    }

    /** The tab closed; returns the conversation it ran, null if it was not such a tab. */
    fun remove(id: String): String? {
        commands.remove(id) ?: return null
        val sid = sids.remove(id)
        sessionIds = sids.values.toSet()
        return sid
    }

    operator fun contains(id: String) = id in commands
    fun command(id: String): List<String>? = commands[id]
    fun sessionId(id: String): String? = sids[id]
}
