package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reading `claude agents --json --all`: the source of every status (stories A1, A3). */
class AgentsJsonTest {
    private val output = """
        some warning printed before the JSON
        [
          {"id":"aaaa1111","cwd":"C:\\Projects\\Core","kind":"background","startedAt":1700000000000,
           "sessionId":"aaaa1111-0000","name":"Fix login","state":"blocked","pid":123},
          {"id":"bbbb2222","cwd":"C:\\Projects\\Core","kind":"background","startedAt":1700000000001,
           "sessionId":"bbbb2222-0000","name":"","state":"done"},
          {"pid":456,"cwd":"C:\\Projects\\Core","kind":"interactive","startedAt":1,"sessionId":"bbbb2222-0000","status":"busy"},
          {"pid":789,"cwd":"C:\\Other","kind":"interactive","startedAt":1,"sessionId":"cccc3333-0000","status":"waiting"},
          {"pid":790,"cwd":"C:\\Other","kind":"interactive","startedAt":1,"status":"idle"}
        ]
    """.trimIndent()

    private val snap = ClaudeCli.parseAgents(output) { it == 456 }

    @Test
    fun `background sessions with their fields`() {
        assertEquals(listOf("aaaa1111", "bbbb2222"), snap.background.map { it.id })
        val a = snap.background[0]
        assertEquals("aaaa1111-0000", a.sessionId)
        assertEquals("Fix login", a.name)
        assertEquals("C:\\Projects\\Core", a.cwd)
        assertEquals("blocked", a.state)
        assertEquals(1700000000000L, a.startedAt)
        assertTrue(a.live, "a pid means a running process")
        assertFalse(snap.background[1].live, "no pid: a dormant record")
    }

    @Test
    fun `a background session open in another terminal`() {
        val b = snap.background[1]
        assertEquals(456, b.elsewherePid)
        assertTrue(b.elsewhereBusy)
        assertTrue(b.elsewhereInAir)
        assertNull(snap.background[0].elsewherePid)
    }

    @Test
    fun `plain claude processes by conversation`() {
        assertEquals(setOf("bbbb2222-0000", "cccc3333-0000"), snap.interactive.keys, "no sessionId: skipped")
        assertTrue(snap.interactive.getValue("bbbb2222-0000").busy)
        val c = snap.interactive.getValue("cccc3333-0000")
        assertTrue(c.waiting)
        assertFalse(c.busy)
        assertFalse(c.inAir)
    }

    @Test
    fun `no JSON at all is an empty list`() {
        val empty = ClaudeCli.parseAgents("No agents.")
        assertTrue(empty.background.isEmpty())
        assertTrue(empty.interactive.isEmpty())
    }
}
