package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals

/** Story A1: what status each session shows (list row, tab icon, notifications). */
class AgentStatusTest {
    private val bg = agent("s1")

    @Test
    fun `background blocked waits for you`() =
        assertEquals(Status.WAITING, bg.copy(state = "blocked").kind)

    @Test
    fun `background blocked before the first prompt is just idle`() =
        assertEquals(Status.IDLE, bg.copy(state = "blocked", fresh = true).kind)

    @Test
    fun `live and working is running`() {
        assertEquals(Status.RUNNING, bg.copy(state = "working").kind)
        assertEquals(Status.RUNNING, bg.copy(state = "running").kind)
        assertEquals(Status.RUNNING, bg.copy(state = "busy").kind)
    }

    @Test
    fun `working but the process reports idle is not running`() =
        assertEquals(Status.IDLE, bg.copy(state = "working", status = "idle").kind)

    @Test
    fun `working without a process is not running`() =
        assertEquals(Status.IDLE, bg.copy(state = "working", live = false).kind)

    @Test
    fun `stopped and done`() {
        assertEquals(Status.STOPPED, bg.copy(state = "stopped").kind)
        assertEquals(Status.DONE, bg.copy(state = "done").kind)
    }

    @Test
    fun `only a transcript is a saved conversation`() =
        assertEquals(Status.SAVED, agent("s1", background = false, live = false, state = "").kind)

    @Test
    fun `stopped by auto-stop while waiting keeps waiting`() {
        assertEquals(Status.WAITING, bg.copy(state = "stopped", live = false, parked = true).kind)
        // woken up again: its own state counts
        assertEquals(Status.IDLE, bg.copy(state = "idle", live = true, parked = true).kind)
    }

    @Test
    fun `open in another terminal shows that process`() {
        assertEquals(Status.RUNNING, bg.copy(elsewherePid = 7, elsewhereBusy = true).kind)
        assertEquals(Status.IDLE, bg.copy(state = "blocked", elsewherePid = 7, elsewhereBusy = false).kind)
    }

    @Test
    fun `run by our tab (background off)`() {
        val local = agent("s1", background = false, live = false, state = "")
        assertEquals(Status.IDLE, local.copy(localBusy = false).kind)
        assertEquals(Status.RUNNING, local.copy(localBusy = true).kind)
        assertEquals(Status.WAITING, local.copy(localBusy = false, localWaiting = true).kind)
    }

    @Test
    fun `optimistic status wins`() =
        assertEquals(Status.STARTING, bg.copy(state = "blocked", override = Status.STARTING).kind)
}
