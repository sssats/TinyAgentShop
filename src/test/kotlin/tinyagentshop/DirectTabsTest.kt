package tinyagentshop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DirectTabsTest {
    @Test
    fun `a tab-run session is tracked until its tab closes`() {
        val d = DirectTabs()
        d.put("aaaaaaaa", "aaaaaaaa-1", listOf("claude", "--resume", "aaaaaaaa-1"))
        assertTrue("aaaaaaaa" in d)
        assertEquals(setOf("aaaaaaaa-1"), d.sessionIds)
        assertEquals("aaaaaaaa-1", d.remove("aaaaaaaa"))
        assertFalse("aaaaaaaa" in d)
        assertTrue(d.sessionIds.isEmpty())
        assertNull(d.remove("aaaaaaaa"), "not such a tab any more")
    }

    @Test
    fun `the short id is the first 8 characters of the session id`() =
        assertEquals("1a2b3c4d", shortId("1a2b3c4d-0000-0000-0000-000000000000"))
}
