package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Optimistic actions (S1, S4): what the list shows while a CLI call is in flight. */
class SessionOverlayTest {
    private val listed = listOf(agent("aaaaaaaa-1"), agent("bbbbbbbb-2"))

    @Test
    fun `a starting placeholder comes first, a listed one shows as starting`() {
        val o = SessionOverlay()
        val key = o.newKey()
        o.starting[key] = agent(key).copy(id = key)
        o.starting["aaaaaaaa"] = listed[0]
        val shown = o.apply(listed)
        assertEquals(key, shown.first().id)
        assertEquals(Status.STARTING, shown.single { it.id == "aaaaaaaa" }.kind)
    }

    @Test
    fun `a deleted session is gone at once, a stopped one shows as stopped`() {
        val o = SessionOverlay()
        o.hidden += "aaaaaaaa"
        o.forced["bbbbbbbb"] = Status.STOPPED
        val shown = o.apply(listed)
        assertEquals(listOf("bbbbbbbb"), shown.map { it.id })
        assertEquals(Status.STOPPED, shown[0].kind)
    }

    @Test
    fun `a fresh tab-run session is shown until it is listed`() {
        val o = SessionOverlay()
        o.fresh["cccccccc"] = agent("cccccccc-3", background = false)
        assertEquals(3, o.apply(listed).size)
        assertEquals("cccccccc", o.find(listed, "cccccccc")?.id)
        val later = listed + agent("cccccccc-3", background = false)
        o.dropListed(later)
        assertNull(o.fresh["cccccccc"])
        assertEquals(3, o.apply(later).size, "once, not twice")
    }
}
