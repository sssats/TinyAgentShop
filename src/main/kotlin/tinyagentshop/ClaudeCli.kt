package tinyagentshop

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.execution.process.ProcessOutput
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.util.SystemInfo
import java.io.File

enum class Status(val rank: Int, val label: String) {
    WAITING(0, "needs input"), STARTING(1, "starting"), RUNNING(1, "running"), IDLE(2, "idle"), STOPPED(3, "stopped"),
    DONE(4, "done"), SAVED(5, "saved conversation")
}

/**
 * One Claude Code conversation of this project. Either a background session (`claude agents`),
 * or only a saved transcript (what `/resume` lists), maybe open in some other terminal.
 * Enriched with what we read from its transcript ([title], [lastActivity]) and git checkout ([branch]).
 */
data class Agent(
    /** short id: what `claude attach` takes; the first 8 chars of [sessionId] */
    val id: String,
    val sessionId: String,
    val name: String,
    val cwd: String,
    val state: String,
    val status: String,
    val startedAt: Long,
    /** false: only a saved transcript, no background session yet */
    val background: Boolean = true,
    /** pid of a plain `claude` process that has this conversation open in some other terminal */
    val elsewherePid: Int? = null,
    val elsewhereBusy: Boolean = false,
    /** that other process belongs to JetBrains Air */
    val elsewhereInAir: Boolean = false,
    val title: String = "",
    val lastActivity: Long = startedAt,
    val branch: String? = null,
    /** no transcript yet: nobody has sent the first prompt */
    val fresh: Boolean = false,
    /** a background session with a running process (not a dormant record) */
    val live: Boolean = false,
    /** auto-stopped while it was waiting for you: keeps showing as waiting */
    val parked: Boolean = false,
    /** optimistic status the UI shows while a CLI call for this session is in flight */
    val override: Status? = null,
    /** run directly by a tab of ours (`claude --resume`, no background session): busy or not */
    val localBusy: Boolean? = null,
    /** run by a tab of ours and waiting for you: a question / permission open, or a turn ended you have not seen */
    val localWaiting: Boolean = false,
) {
    val openElsewhere get() = elsewherePid != null

    val kind: Status
        get() = when {
            override != null -> override
            localBusy != null -> when {
                localWaiting -> Status.WAITING
                localBusy -> Status.RUNNING
                else -> Status.IDLE
            }
            openElsewhere -> if (elsewhereBusy) Status.RUNNING else Status.IDLE
            !background -> Status.SAVED
            parked && !live -> Status.WAITING
            state == "blocked" && fresh -> Status.IDLE
            state == "blocked" -> Status.WAITING
            // `state` can stay "working" after the turn ended; a live process reporting "idle" is not running
            live && (state == "working" || state == "running" || state == "busy") && status != "idle" -> Status.RUNNING
            state == "stopped" -> Status.STOPPED
            state == "done" -> Status.DONE
            else -> Status.IDLE
        }
}

/** The short id of a session: what `claude attach` takes, and how the plugin keys its tabs. */
fun shortId(sessionId: String): String = sessionId.take(8)

/** A plain `claude` process that has a conversation open (another terminal, or Air). */
data class Interactive(val pid: Int?, val busy: Boolean, val inAir: Boolean, val waiting: Boolean = false)

class Snapshot(val background: List<Agent>, val interactive: Map<String, Interactive>)

/** Thin wrapper over the `claude` CLI. Every call blocks: run it off the EDT. */
object ClaudeCli {
    private val LOG = logger<ClaudeCli>()
    private val ANSI = Regex("\u001B\\[[;?0-9]*[A-Za-z]")
    private val BACKGROUNDED = Regex("backgrounded\\s*·\\s*([0-9a-f]{6,})")

    val exe: String by lazy {
        val name = if (SystemInfo.isWindows) "claude.exe" else "claude"
        @Suppress("DEPRECATION")
        PathEnvironmentVariableUtil.findInPath(name)?.path
            ?: File(System.getProperty("user.home"), ".local/bin/$name").takeIf { it.isFile }?.path
            ?: name
    }

    private fun run(cwd: String?, args: List<String>, timeoutMs: Int = 30_000): ProcessOutput {
        val cmd = GeneralCommandLine(listOf(exe) + args)
            .withCharset(Charsets.UTF_8)
            .withEnvironment("NO_COLOR", "1")
        if (cwd != null) cmd.withWorkDirectory(cwd)
        return ExecUtil.execAndGetOutput(cmd, timeoutMs)
    }

    /** Background sessions (finished ones too) and plain `claude` processes; null when the CLI call failed. */
    fun list(): Snapshot? {
        val out = run(null, listOf("agents", "--json", "--all"))
        if (out.exitCode != 0) {
            LOG.warn("claude agents failed (${out.exitCode}): ${out.stderr}")
            return null
        }
        return parseAgents(out.stdout, ::startedByAir)
    }

    /** `claude agents --json` output (anything before the JSON array is skipped); [inAir]: is that pid Air's. */
    fun parseAgents(stdout: String, inAir: (Int) -> Boolean = { false }): Snapshot {
        val start = stdout.indexOf('[')
        if (start < 0) return Snapshot(emptyList(), emptyMap())
        val entries = JsonParser.parseString(stdout.substring(start)).asJsonArray.map { it.asJsonObject }
        // plain `claude` processes, by conversation: such a session cannot be attached here
        val interactive = entries.filter { it.str("kind") == "interactive" && it.str("sessionId").isNotEmpty() }
            .associate {
                val pid = it.str("pid").toIntOrNull()
                it.str("sessionId") to Interactive(
                    pid, it.str("status") == "busy", pid != null && inAir(pid), waiting = it.str("status") == "waiting",
                )
            }
        val bg = entries.mapNotNull { o ->
            if (o.str("kind") != "background") return@mapNotNull null
            val other = interactive[o.str("sessionId")]
            Agent(
                elsewherePid = other?.pid ?: other?.let { -1 },
                elsewhereBusy = other?.busy == true,
                elsewhereInAir = other?.inAir == true,
                live = o.str("pid").isNotEmpty(),
                id = o.str("id"),
                sessionId = o.str("sessionId"),
                name = o.str("name"),
                cwd = o.str("cwd"),
                state = o.str("state"),
                status = o.str("status"),
                startedAt = o.get("startedAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
            )
        }
        return Snapshot(bg, interactive)
    }

    /** Continues a saved conversation as a background session under the same id; returns its short id. */
    fun resumeInBackground(cwd: String, sessionId: String): String {
        val out = run(cwd, listOf("--bg", "--resume", sessionId), timeoutMs = 120_000)
        val text = (out.stdout + "\n" + out.stderr).replace(ANSI, "")
        return BACKGROUNDED.find(text)?.groupValues?.get(1)
            ?: throw ExecutionException("claude --bg --resume did not report a session id:\n$text")
    }

    /**
     * Starts an idle background session in [cwd]; returns its short id.
     * [worktree]: null = no worktree, "" = worktree with a generated name, else the worktree name.
     */
    fun create(cwd: String, name: String?, worktree: String?): String {
        val args = mutableListOf("--bg")
        if (!name.isNullOrBlank()) args += listOf("-n", name.trim())
        if (worktree != null) {
            args += "-w"
            if (worktree.isNotBlank()) args += worktree.trim()
        }
        val out = run(cwd, args, timeoutMs = 120_000)
        val text = (out.stdout + "\n" + out.stderr).replace(ANSI, "")
        return BACKGROUNDED.find(text)?.groupValues?.get(1)
            ?: throw ExecutionException("claude --bg did not report a session id:\n$text")
    }

    /** Air runs each of its Claude sessions under an `air-session` process. */
    private val airPids = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()

    private fun startedByAir(pid: Int): Boolean = airPids.getOrPut(pid) {
        val parent = ProcessHandle.of(pid.toLong()).flatMap { it.parent() }.flatMap { it.info().command() }.orElse("")
        parent.contains("air-session", ignoreCase = true)
    }

    fun stop(id: String): ProcessOutput = run(null, listOf("stop", id))

    fun remove(id: String): ProcessOutput = run(null, listOf("rm", id))

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString ?: ""
}
