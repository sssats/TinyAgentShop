package tinyagentshop

import com.google.gson.JsonParser
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/** A saved conversation: `~/.claude/projects/<dir>/<sessionId>.jsonl`, what `/resume` lists. */
data class Transcript(val sessionId: String, val cwd: String, val mtime: Long, val title: String?)

/**
 * Reads Claude Code's transcript folder: every conversation ever started, in any directory.
 * A file is parsed again only when it changes; its cwd is read once.
 */
object SessionCatalog {
    private val projectsDir = File(System.getProperty("user.home"), ".claude/projects")
    private val TITLE = Regex("\"type\":\"(custom-title|ai-title)\",\"(?:customTitle|aiTitle)\":\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val CWD = Regex("\"cwd\":\"((?:[^\"\\\\]|\\\\.)*)\"")
    private const val HEAD = 256 * 1024L
    private const val TAIL = 512 * 1024L
    private const val WHOLE_LIMIT = 8 * 1024 * 1024L

    private class Meta {
        var cwd: String? = null
        var hasUser = false
        var titleMtime = -1L
        var title: String? = null
    }

    private val meta = ConcurrentHashMap<String, Meta>()
    private val gitDirs = ConcurrentHashMap<String, File>()

    /** Conversations with at least one message, like `/resume` shows. */
    fun scan(): List<Transcript> {
        val out = ArrayList<Transcript>()
        val dirs = projectsDir.listFiles { f -> f.isDirectory } ?: return out
        for (dir in dirs) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") } ?: continue
            for (f in files) {
                val m = meta.getOrPut(f.path) { Meta() }
                val mtime = f.lastModified()
                if (m.cwd == null || !m.hasUser) {
                    val head = runCatching { read(f, 0, HEAD) }.getOrDefault("")
                    if (m.cwd == null) m.cwd = CWD.find(head)?.let { unescape(it.groupValues[1]) }
                    m.hasUser = m.hasUser || f.length() > HEAD || head.contains("\"type\":\"user\"")
                }
                val cwd = m.cwd ?: continue
                if (!m.hasUser) continue
                if (m.titleMtime != mtime) {
                    m.title = runCatching { title(f) }.getOrNull()
                    m.titleMtime = mtime
                }
                out += Transcript(f.name.removeSuffix(".jsonl"), cwd, mtime, m.title)
            }
        }
        return out
    }

    /** The last `/rename` title, else the last title Claude generated. */
    private fun title(file: File): String? {
        val len = file.length()
        pick(read(file, maxOf(0L, len - TAIL), TAIL))?.let { return it }
        return if (len in (TAIL + 1)..WHOLE_LIMIT) pick(file.readText()) else null
    }

    private fun pick(text: String): String? {
        var custom: String? = null
        var ai: String? = null
        for (m in TITLE.findAll(text)) {
            val value = unescape(m.groupValues[2])
            if (m.groupValues[1] == "custom-title") custom = value else ai = value
        }
        return (custom ?: ai)?.takeIf { it.isNotBlank() }
    }

    private fun unescape(s: String): String = runCatching { JsonParser.parseString("\"$s\"").asString }.getOrDefault(s)

    private fun read(file: File, from: Long, bytes: Long): String = RandomAccessFile(file, "r").use { raf ->
        val start = minOf(from, raf.length())
        raf.seek(start)
        val buf = ByteArray(minOf(bytes, raf.length() - start).toInt())
        raf.readFully(buf)
        String(buf, Charsets.UTF_8)
    }

    /** Current branch of the checkout that holds [cwd], read straight from `.git/HEAD`. */
    fun branch(cwd: String): String? {
        val gitDir = gitDirs[cwd]?.takeIf { it.exists() } ?: findGitDir(File(cwd))?.also { gitDirs[cwd] = it } ?: return null
        val head = File(gitDir, "HEAD").takeIf { it.isFile }?.readText()?.trim() ?: return null
        return if (head.startsWith("ref:")) head.removePrefix("ref:").trim().removePrefix("refs/heads/") else head.take(7)
    }

    private fun findGitDir(start: File): File? {
        var dir: File? = start
        while (dir != null) {
            val git = File(dir, ".git")
            if (git.isDirectory) return git
            if (git.isFile) { // worktree: "gitdir: <path>"
                val line = git.readText().trim()
                if (line.startsWith("gitdir:")) {
                    val p = File(line.removePrefix("gitdir:").trim())
                    return if (p.isAbsolute) p else File(dir, p.path)
                }
            }
            dir = dir.parentFile
        }
        return null
    }
}
