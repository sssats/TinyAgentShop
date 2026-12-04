package tinyagentshop

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.wm.ToolWindowManager

/**
 * Actions on an open session tab. From the editor tab menu ([fromEditor] = true, registered in plugin.xml)
 * they act on the tab's [SessionFile]; from the tool window header on the selected session tab.
 */
abstract class SessionTabAction(private val fromEditor: Boolean) : DumbAwareAction() {
    protected fun target(e: AnActionEvent): String? {
        if (fromEditor) return (e.getData(CommonDataKeys.VIRTUAL_FILE) as? SessionFile)?.id
        val project = e.project ?: return null
        val tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return null
        return tw.contentManager.selectedContent?.getUserData(SessionManager.SESSION_ID)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = target(e) != null
    }

    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun actionPerformed(e: AnActionEvent) {
        val id = target(e) ?: return
        run(SessionManager.get(e.project ?: return), id)
    }

    abstract fun run(m: SessionManager, id: String)
}

class MoveSessionTabAction(fromEditor: Boolean = true) : SessionTabAction(fromEditor) {
    init {
        templatePresentation.text = if (fromEditor) "Move Session to Sidebar" else "Move Session to Editor"
        templatePresentation.icon = if (fromEditor) AllIcons.Actions.MoveToLeftTop else AllIcons.Actions.MoveToWindow
    }

    override fun run(m: SessionManager, id: String) = m.move(id, toEditor = !m.isInEditor(id))
}

class RenameSessionTabAction(fromEditor: Boolean = true) : SessionTabAction(fromEditor) {
    init {
        templatePresentation.text = "Rename Session…"
        templatePresentation.icon = AllIcons.Actions.Edit
    }

    override fun run(m: SessionManager, id: String) = m.renameInteractive(id)
}

class ReattachSessionTabAction(fromEditor: Boolean = true) : SessionTabAction(fromEditor) {
    init {
        templatePresentation.text = "Reattach Session"
        templatePresentation.description = "Restart the attach client; the session keeps running"
        templatePresentation.icon = AllIcons.Actions.Restart
    }

    override fun run(m: SessionManager, id: String) = m.reattach(id)
}

class ShowInListSessionTabAction(fromEditor: Boolean = true) : SessionTabAction(fromEditor) {
    init {
        templatePresentation.text = "Show in Session List"
        templatePresentation.description = "Select this session in the Agent Shop list"
        templatePresentation.icon = AllIcons.General.Locate
    }

    override fun run(m: SessionManager, id: String) = revealInList(m.project, id)
}
