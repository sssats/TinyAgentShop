package tinyagentshop

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.IdeFocusManager
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingConstants

/**
 * The body of a session tab (tool window content or editor). It exists before the session does:
 * a new or waking session shows "Starting…" here at once, and the terminal replaces it when the CLI answers.
 */
class SessionHost(private val project: Project, private val parent: Disposable) : JPanel(BorderLayout()) {
    var view: SessionView? = null
        private set

    val focusTarget: JComponent get() = view?.preferredFocusableComponent ?: this

    fun showStarting(text: String) {
        removeAll()
        add(JBLabel(text, AnimatedIcon.Default.INSTANCE, SwingConstants.CENTER).apply {
            foreground = UIUtil.getContextHelpForeground()
            border = JBUI.Borders.empty(16)
        }, BorderLayout.CENTER)
        revalidate(); repaint()
    }

    fun attach(id: String, cwd: String, command: List<String>? = null): SessionView {
        removeAll()
        val v = if (command == null) SessionView(project, parent, id, cwd) else SessionView(project, parent, id, cwd, command)
        add(v.component, BorderLayout.CENTER)
        view = v
        revalidate(); repaint()
        if (UIUtil.isShowing(this)) IdeFocusManager.getInstance(project).requestFocus(v.preferredFocusableComponent, true)
        return v
    }
}
