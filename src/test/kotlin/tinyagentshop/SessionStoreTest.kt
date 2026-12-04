package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Story S4: folders are labels kept by the plugin. */
class SessionStoreTest {
    private val s = store(listOf(folder("a", "Work"), folder("b", "Bugs", parent = "a")), mapOf("x" to "b", "y" to "gone"))

    @Test
    fun `a session's folder`() = assertEquals("b", s.folderOf("x")?.id)

    @Test
    fun `a label pointing at a deleted folder is ignored`() = assertNull(s.folderOf("y"))

    @Test
    fun `inside a folder means in it or in a subfolder`() {
        assertTrue(s.isInside("b", "a"))
        assertTrue(s.isInside("b", "b"))
        assertFalse(s.isInside("a", "b"))
        assertFalse(s.isInside(null, "a"))
    }

    private fun order(st: SessionStore, parent: String = "") =
        st.state.folders.filter { it.parentId == parent }.map { it.id }

    @Test
    fun `a folder moves before another one`() {
        val st = store(listOf(folder("a"), folder("b"), folder("c")))
        assertTrue(st.placeFolder("c", "", beforeId = "a"))
        assertEquals(listOf("c", "a", "b"), order(st))
    }

    @Test
    fun `a folder moves to the end`() {
        val st = store(listOf(folder("a"), folder("b"), folder("c")))
        st.placeFolder("a", "", beforeId = null)
        assertEquals(listOf("b", "c", "a"), order(st))
    }

    @Test
    fun `a folder moves between the subfolders of another`() {
        val st = store(listOf(folder("top"), folder("x", parent = "top"), folder("y", parent = "top"), folder("loose")))
        st.placeFolder("loose", "top", beforeId = "y")
        assertEquals(listOf("x", "loose", "y"), order(st, "top"))
        assertEquals(listOf("top"), order(st))
    }

    @Test
    fun `a folder never goes into itself or its subfolder`() {
        val st = store(listOf(folder("top"), folder("sub", parent = "top")))
        assertFalse(st.placeFolder("top", "sub", beforeId = null))
        assertFalse(st.placeFolder("top", "top", beforeId = null))
        assertEquals(listOf("top"), order(st))
    }

    @Test
    fun `folder path for display`() = assertEquals("Work / Bugs", s.folderPath("b"))
}
