package tinyagentshop

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTabsManager
import com.intellij.terminal.ui.TerminalWidget
import org.jetbrains.plugins.terminal.LocalTerminalDirectRunner
import org.jetbrains.plugins.terminal.shellStartupOptions
import java.awt.BorderLayout
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke

private val LOG = logger<SessionView>()

/**
 * A line feed (what Ctrl+J sends): Claude Code inserts a new line without submitting.
 * Not ESC + Enter: if the two bytes arrive apart, Claude reads the lone ESC as "interrupt" / "clear input".
 */
private const val NEW_LINE = "\n"

/**
 * One session tab: a terminal running [command], `claude attach <id>` by default.
 * Disposing it kills that process: for `attach` only the client goes, the background session keeps running.
 *
 * Uses the new (reworked) terminal of the IDE, as the Terminal tool window and Air do: it draws box-drawing
 * characters without gaps and pastes clipboard images as file paths, which Claude Code attaches.
 * Falls back to the classic terminal if the new one is unavailable.
 */
class SessionView(
    project: Project, parent: Disposable, val id: String, cwd: String,
    command: List<String> = listOf(ClaudeCli.exe, "attach", id),
) {
    private val terminal: Terminal = try {
        NewTerminal(project, parent, command, cwd)
    } catch (e: Throwable) {
        LOG.warn("New terminal unavailable, using the classic one", e)
        ClassicTerminal(project, parent, command, cwd)
    }

    val component: JComponent = JPanel(BorderLayout()).apply { add(terminal.component, BorderLayout.CENTER) }
    val preferredFocusableComponent: JComponent get() = terminal.focusable

    init {
        // Shift+Enter in the editor area belongs to the IDE (it moves / splits the tab). A shortcut registered on
        // our own component is checked before the keymap, so inside a session it becomes a new line for Claude.
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = newLine()
        }.registerCustomShortcutSet(
            CustomShortcutSet(KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), null)),
            component, parent,
        )
    }

    /** Types [text] into the session, as if the user did. */
    fun type(text: String) = terminal.type(text)

    /**
     * A new line for Claude: presses Ctrl+J in the terminal, so the terminal encodes it exactly as when the user
     * presses it (sending "\n" as text stopped working: the terminal may turn it into Enter).
     * Dispatched to the component directly, so the IDE keymap (Ctrl+J = live templates) never sees it.
     */
    private fun newLine() {
        val target = terminal.focusable
        val now = System.currentTimeMillis()
        val pressed = KeyEvent(target, KeyEvent.KEY_PRESSED, now, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_J, '\n')
        target.dispatchEvent(pressed)
        if (!pressed.isConsumed) {
            val typed = KeyEvent(target, KeyEvent.KEY_TYPED, now, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_UNDEFINED, '\n')
            target.dispatchEvent(typed)
            if (!typed.isConsumed) type(NEW_LINE)
        }
        target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_RELEASED, now, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_J, '\n'))
    }
}

/**
 * Fullscreen renderer for a `claude` the tab runs itself (background mode off): the prompt stays at the bottom, as
 * with `claude attach` (background sessions always render fullscreen). The classic renderer draws from the top down.
 */
private val CLAUDE_ENV = mapOf("CLAUDE_CODE_NO_FLICKER" to "1")

private interface Terminal {
    val component: JComponent
    val focusable: JComponent
    fun type(text: String)
}

private class NewTerminal(project: Project, parent: Disposable, command: List<String>, cwd: String) : Terminal {
    private val tab: TerminalToolWindowTab

    init {
        val manager = TerminalToolWindowTabsManager.getInstance(project)
        tab = manager.createTabBuilder()
            .shellCommand(command)
            .workingDirectory(cwd)
            .envVariables(CLAUDE_ENV)
            .tabName("Claude")
            .shouldAddToToolWindow(false)   // we host it ourselves: our tool window or an editor tab
            .restoreOnProjectReopen(false)  // the plugin restores its own tabs
            .closeOnProcessTermination(false)
            .requestFocus(false)
            .createTab()
        Disposer.register(parent) {
            val content = tab.content
            if (content.manager != null) manager.closeTab(tab) else content.release()
        }
    }

    override val component: JComponent get() = tab.content.component
    override val focusable: JComponent get() = tab.view.preferredFocusableComponent
    override fun type(text: String) = tab.view.sendText(text)
}

private class ClassicTerminal(project: Project, parent: Disposable, command: List<String>, cwd: String) : Terminal {
    private val widget: TerminalWidget

    init {
        val options = shellStartupOptions(cwd) { it.shellCommand(command).envVariables(CLAUDE_ENV) }
        widget = LocalTerminalDirectRunner.createTerminalRunner(project).startShellTerminalWidget(parent, options, true)
    }

    override val component: JComponent get() = widget.component
    override val focusable: JComponent get() = widget.preferredFocusableComponent
    override fun type(text: String) = widget.ttyConnectorAccessor.executeWithTtyConnector { it.write(text) }
}
