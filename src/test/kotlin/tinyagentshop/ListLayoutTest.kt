package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Stories L1–L3: the shape of the session list. */
class ListLayoutTest {
    private val base = "C:\\Projects\\Core"
    private val tmp = "C:\\Temp"

    private fun layout(store: SessionStore, extra: Map<String, Int> = emptyMap()) =
        ListLayout(store, base, extra, tmpDir = tmp, home = "C:\\Users\\me")

    private fun labels(groups: List<LayoutGroup>) = groups.map { it.label }

    @Test
    fun `folders, then the project, then other directories by name, temporary last`() {
        val s = store(listOf(folder("f1", "Bugs"), folder("f2", "Ideas")), mapOf("in-folder" to "f1"))
        val groups = layout(s).build(listOf(
            agent("in-folder", cwd = "C:\\Elsewhere\\zeta"),
            agent("mine", cwd = base),
            agent("mine-sub", cwd = "$base\\src"),
            agent("z", cwd = "C:\\Elsewhere\\zeta", lastActivity = 9),
            agent("a", cwd = "C:\\Elsewhere\\Alpha"),
            agent("t1", cwd = "$tmp\\claude-1"),
            agent("t2", cwd = "$tmp\\claude-2"),
        ))
        assertEquals(listOf("Bugs", "Ideas", "Core", "Alpha", "zeta", "Temporary directories"), labels(groups))
        assertEquals(ListLayout.PROJECT_KEY, groups[2].key)
        assertEquals(setOf("mine", "mine-sub"), groups[2].members.map { it.sessionId }.toSet())
        assertEquals(2, groups[5].members.size, "all temporary directories in one section")
        assertNull(groups[5].cwd, "no \"+\" for temporary directories")
    }

    @Test
    fun `the temp directory given by its short 8_3 name still matches`() {
        val long = java.io.File(System.getProperty("java.io.tmpdir")).canonicalPath
        val short = System.getenv("TEMP")?.takeIf { "~" in it } ?: return // no short name on this machine
        val l = ListLayout(store(), base, tmpDir = short)
        assertTrue(l.isTemp(long + java.io.File.separator + "claude-1"))
    }

    @Test
    fun `a session in a folder is only in that folder`() {
        val s = store(listOf(folder("f1")), mapOf("x" to "f1"))
        val groups = layout(s).build(listOf(agent("x", cwd = base)))
        assertEquals(listOf("f1"), labels(groups), "no project section: its only session is in the folder")
        assertEquals(listOf("x"), groups[0].rows.map { it.agent.sessionId })
    }

    @Test
    fun `activity does not reorder sections`() {
        val s = store()
        val a = agent("a", cwd = "C:\\Elsewhere\\Alpha", lastActivity = 1)
        val b = agent("b", cwd = "C:\\Elsewhere\\Beta", lastActivity = 2)
        assertEquals(listOf("Alpha", "Beta"), labels(layout(s).build(listOf(a, b))))
        assertEquals(listOf("Alpha", "Beta"), labels(layout(s).build(listOf(a.copy(lastActivity = 99), b))))
    }

    @Test
    fun `archived sessions only with show archived`() {
        val s = store().apply { state.archived = mutableListOf("old") }
        val list = listOf(agent("old", cwd = base), agent("new", cwd = base))
        assertEquals(listOf("new"), layout(s).build(list)[0].members.map { it.sessionId })
        s.state.showArchived = true
        assertEquals(setOf("old", "new"), layout(s).build(list)[0].members.map { it.sessionId }.toSet())
    }

    @Test
    fun `a session just archived stays for a moment`() {
        val s = store().apply { state.archived = mutableListOf("old") }
        val list = listOf(agent("old", cwd = base))
        val kept = ListLayout(s, base, keep = setOf("old"), tmpDir = tmp).build(list)
        assertEquals(listOf("old"), kept[0].rows.map { it.agent.sessionId })
    }

    @Test
    fun `project and folders start open, other directories closed`() {
        val s = store(listOf(folder("f1")), mapOf("x" to "f1"))
        val groups = layout(s).build(listOf(agent("x"), agent("p", cwd = base), agent("o", cwd = "C:\\Other")))
        assertEquals(listOf(true, true, false), groups.map { it.open })
        val other = groups[2]
        assertTrue(other.rows.isEmpty(), "a closed group has no rows")
        assertEquals(1, other.members.size, "but still counts its sessions")
    }

    @Test
    fun `a toggled group remembers its state`() {
        val s = store().apply { state.expanded = mutableMapOf(ListLayout.PROJECT_KEY to false, "dir:C:\\Other" to true) }
        val groups = layout(s).build(listOf(agent("p", cwd = base), agent("o", cwd = "C:\\Other")))
        assertFalse(groups[0].open)
        assertTrue(groups[0].rows.isEmpty())
        assertTrue(groups[1].open)
        assertEquals(listOf("o"), groups[1].rows.map { it.agent.sessionId })
    }

    @Test
    fun `five most recent, then show more 20 at a time, then show less`() {
        val list = (1..30).map { agent("s$it", cwd = base, lastActivity = it.toLong()) }
        val short = layout(store()).build(list)[0]
        assertEquals(listOf("s30", "s29", "s28", "s27", "s26"), short.rows.map { it.agent.sessionId })
        assertEquals(25, short.more)

        val once = layout(store(), extra = mapOf(ListLayout.PROJECT_KEY to 20)).build(list)[0]
        assertEquals(25, once.rows.size)
        assertEquals(5, once.more, "still some left: Show more")

        val all = layout(store(), extra = mapOf(ListLayout.PROJECT_KEY to 40)).build(list)[0]
        assertEquals(30, all.rows.size)
        assertEquals(0, all.more, "0 = Show less")

        assertNull(layout(store()).build(list.take(5))[0].more, "five or fewer: no row")
    }

    @Test
    fun `nested folders - subfolders inside, members include them`() {
        val s = store(listOf(folder("top"), folder("sub", parent = "top")), mapOf("a" to "top", "b" to "sub"))
        val groups = layout(s).build(listOf(agent("a"), agent("b")))
        assertEquals(listOf("top"), labels(groups), "a subfolder is not a top-level group")
        val top = groups[0]
        assertEquals(2, top.members.size)
        assertEquals(listOf("sub"), labels(top.subgroups))
        assertEquals(listOf("a"), top.rows.map { it.agent.sessionId })
        assertEquals(listOf("b"), top.subgroups[0].rows.map { it.agent.sessionId })
    }

    @Test
    fun `a closed folder hides its subfolders and rows`() {
        val s = store(listOf(folder("top"), folder("sub", parent = "top")), mapOf("a" to "top", "b" to "sub"))
            .apply { state.expanded = mutableMapOf("folder:top" to false) }
        val top = layout(s).build(listOf(agent("a"), agent("b")))[0]
        assertTrue(top.subgroups.isEmpty())
        assertTrue(top.rows.isEmpty())
        assertNull(top.more)
        assertEquals(2, top.members.size)
    }

    @Test
    fun `where a row lives is tagged when its group does not say it`() {
        val s = store(listOf(folder("f1")), mapOf("in" to "f1", "out" to "f1"))
            .apply { state.expanded = mutableMapOf("dir:${ListLayout.TEMP_KEY}" to true) }
        val groups = layout(s).build(listOf(
            agent("in", cwd = base),
            agent("out", cwd = "C:\\Users\\me\\repo"),
            agent("t", cwd = "$tmp\\claude-1"),
        ))
        val tags = groups[0].rows.associate { it.agent.sessionId to it.tag }
        assertNull(tags["in"], "a project session in a folder: no tag")
        assertEquals("~\\repo", tags["out"], "outside the project: its directory, home as ~")
        assertEquals("C:\\Temp\\claude-1", groups.last().rows.single().tag, "temporary: which one")
    }

    private fun search(s: SessionStore, q: String, agents: List<Agent>) =
        ListLayout(s, base, tmpDir = tmp, home = "C:\\Users\\me", query = q).build(agents)

    @Test
    fun `search keeps only groups with something found, open and in full`() {
        val s = store(listOf(folder("f1", "Bugs"), folder("f2", "Ideas")), mapOf("b1" to "f1"))
            .apply { state.expanded = mutableMapOf("dir:C:\\Other" to false) }
        val list = listOf(
            agent("b1"), agent("p1", cwd = base), agent("o1", cwd = "C:\\Other"),
        ).map { it.copy(title = if (it.sessionId == "o1") "Fix login" else "Other work") }
        val groups = search(s, "LOGIN", list)
        assertEquals(listOf("Other"), labels(groups), "folders, the project and empty folders without a hit are gone")
        assertTrue(groups[0].open, "a closed section opens while searching")
        assertEquals(listOf("o1"), groups[0].rows.map { it.agent.sessionId })
    }

    @Test
    fun `a folder whose name is found keeps all its sessions`() {
        val s = store(listOf(folder("f1", "Bugs")), mapOf("a" to "f1", "b" to "f1"))
        val groups = search(s, "bug", listOf(agent("a"), agent("b")))
        assertEquals(listOf("Bugs"), labels(groups))
        assertEquals(2, groups[0].rows.size)
    }

    @Test
    fun `search shows every match, no Show more`() {
        val list = (1..12).map { agent("s$it", cwd = base, lastActivity = it.toLong()).copy(title = "task $it") }
        val g = search(store(), "task", list)[0]
        assertEquals(12, g.rows.size)
        assertNull(g.more)
    }
}
