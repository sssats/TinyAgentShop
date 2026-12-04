package tinyagentshop

/**
 * Decisions about sessions that need no IDE: kept apart so they are covered by unit tests.
 */
object SessionRules {
    /**
     * A `claude` run by one of our tabs waits for you when a question is open, or when it is idle and its
     * conversation file changed after you last looked at the tab ([seenMtime]): a turn ended that you have not seen.
     * Polling `busy` alone would miss turns shorter than the poll.
     */
    fun localWaiting(process: Interactive?, mtime: Long, seenMtime: Long): Boolean =
        process?.waiting == true || (process != null && !process.busy && mtime > seenMtime)

    /**
     * Live background sessions to stop: not running, not open in a tab here ([openIds]) or in another terminal,
     * and idle (last activity or last touch here, whichever is later) for more than [minutes].
     */
    fun idleToStop(list: List<Agent>, openIds: Set<String>, touched: Map<String, Long>, now: Long, minutes: Int): List<Agent> =
        list.filter { a ->
            a.background && a.live && a.kind != Status.RUNNING && !a.openElsewhere && a.id !in openIds &&
                now - maxOf(a.lastActivity, touched[a.id] ?: 0L) > minutes * 60_000L
        }

    /**
     * Sessions to tell the user about: they became waiting since [before] (the statuses of the last list).
     * Not on the first list ([before] null), not on a session's first sighting, not when auto-stopped while waiting
     * (parked), and not for [quiet] ones (on screen, archived).
     */
    fun newlyWaiting(before: Map<String, Status>?, agents: List<Agent>, quiet: (Agent) -> Boolean): List<Agent> {
        if (before == null) return emptyList()
        return agents.filter { a ->
            val was = before[a.sessionId]
            was != null && a.kind == Status.WAITING && was != Status.WAITING && !a.parked && !quiet(a)
        }
    }
}
