package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionRulesTest {
    // ---- story A1, background off: "waiting for you" ----

    private val idle = Interactive(pid = 1, busy = false, inAir = false)

    @Test
    fun `a question open waits`() =
        assertTrue(SessionRules.localWaiting(idle.copy(waiting = true), mtime = 10, seenMtime = 10))

    @Test
    fun `idle with a conversation newer than last look waits (even a turn shorter than the poll)`() =
        assertTrue(SessionRules.localWaiting(idle, mtime = 20, seenMtime = 10))

    @Test
    fun `idle and already seen does not wait`() =
        assertFalse(SessionRules.localWaiting(idle, mtime = 10, seenMtime = 10))

    @Test
    fun `working does not wait yet`() =
        assertFalse(SessionRules.localWaiting(idle.copy(busy = true), mtime = 20, seenMtime = 10))

    @Test
    fun `no process (tab closed or claude exited) does not wait`() =
        assertFalse(SessionRules.localWaiting(null, mtime = 20, seenMtime = 10))

    // ---- story A3: who auto-stop stops ----

    private val now = 100 * 60_000L
    private val old = now - 16 * 60_000L

    private fun stop(vararg list: Agent, open: Set<String> = emptySet(), touched: Map<String, Long> = emptyMap()) =
        SessionRules.idleToStop(list.toList(), open, touched, now, minutes = 15).map { it.id }

    @Test
    fun `an idle background session past the limit is stopped`() =
        assertEquals(listOf("s1"), stop(agent("s1", lastActivity = old)))

    @Test
    fun `a waiting one is stopped too`() =
        assertEquals(listOf("s1"), stop(agent("s1", lastActivity = old, state = "blocked")))

    @Test
    fun `recent activity keeps it`() =
        assertEquals(emptyList(), stop(agent("s1", lastActivity = now - 5 * 60_000L)))

    @Test
    fun `touched here recently keeps it`() =
        assertEquals(emptyList(), stop(agent("s1", lastActivity = old), touched = mapOf("s1" to now - 60_000L)))

    @Test
    fun `kept when running, open in a tab, open elsewhere, not live, or not background`() {
        assertEquals(emptyList(), stop(agent("s1", lastActivity = old, state = "working")))
        assertEquals(emptyList(), stop(agent("s1", lastActivity = old), open = setOf("s1")))
        assertEquals(emptyList(), stop(agent("s1", lastActivity = old).copy(elsewherePid = 5)))
        assertEquals(emptyList(), stop(agent("s1", lastActivity = old, live = false)))
        assertEquals(emptyList(), stop(agent("s1", lastActivity = old, background = false)))
    }

    @Test
    fun `told when a session starts waiting, not on its first sighting or when quiet`() {
        val waiting = agent("w", state = "blocked").copy(fresh = false)
        val before = mapOf("w" to Status.IDLE)
        assertEquals(listOf("w"), SessionRules.newlyWaiting(before, listOf(waiting)) { false }.map { it.sessionId })
        assertTrue(SessionRules.newlyWaiting(null, listOf(waiting)) { false }.isEmpty(), "first list after start")
        assertTrue(SessionRules.newlyWaiting(emptyMap(), listOf(waiting)) { false }.isEmpty(), "first sighting")
        assertTrue(SessionRules.newlyWaiting(before, listOf(waiting)) { true }.isEmpty(), "on screen or archived")
        assertTrue(SessionRules.newlyWaiting(mapOf("w" to Status.WAITING), listOf(waiting)) { false }.isEmpty(), "still waiting")
    }
}
