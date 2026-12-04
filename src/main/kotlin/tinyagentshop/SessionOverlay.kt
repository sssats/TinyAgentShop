package tinyagentshop

/**
 * What the list shows on top of `claude agents` while a CLI call is in flight (optimistic UI), and the new
 * tab-run sessions that have no transcript yet. No IDE here. Used on the EDT only.
 */
class SessionOverlay {
    /** key -> placeholder: a new session (temporary key, see [newKey]) or a saved conversation waking up (its id) */
    val starting = LinkedHashMap<String, Agent>()
    /** ids deleted, not yet gone from `claude agents` */
    val hidden = HashSet<String>()
    /** ids stopped, not yet confirmed */
    val forced = HashMap<String, Status>()
    /** tab-run sessions created here that nobody has typed into: no transcript, so shown from here until listed */
    val fresh = LinkedHashMap<String, Agent>()
    private var keys = 0

    /** A temporary key for a session whose id the CLI has not reported yet. */
    fun newKey(): String = "$STARTING_PREFIX${++keys}"

    /** [agents] as the user should see them: placeholders first, deleted ones gone, stopped ones stopped. */
    fun apply(agents: List<Agent>): List<Agent> {
        val list = agents.filter { it.id !in hidden }.map { a ->
            when {
                a.id in starting -> a.copy(override = Status.STARTING)
                forced[a.id] != null -> a.copy(override = forced[a.id])
                else -> a
            }
        }
        val ids = list.mapTo(HashSet()) { it.id }
        return starting.values.filter { it.id !in ids } + fresh.values.filter { it.id !in ids } + list
    }

    /** A session by short id: listed, or only known here. */
    fun find(agents: List<Agent>, id: String): Agent? = agents.find { it.id == id } ?: starting[id] ?: fresh[id]

    /** A fresh session is listed once its transcript exists: it is no longer shown from here. */
    fun dropListed(agents: List<Agent>) {
        fresh.keys.removeAll { id -> agents.any { it.id == id } }
    }

    companion object {
        const val STARTING_PREFIX = "starting-"
    }
}
