package tinyagentshop

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.impl.EditorTabTitleProvider
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import java.beans.PropertyChangeListener
import javax.swing.JComponent

object SessionFileType : FileType {
    override fun getName() = "ClaudeSession"
    override fun getDescription() = "Claude Code session"
    override fun getDefaultExtension() = ""
    override fun getIcon() = CLAUDE_ICON
    override fun isBinary() = true
    override fun isReadOnly() = true
}

/** In-memory file that stands for a session in the editor area. */
class SessionFile(id: String, val cwd: String) : LightVirtualFile("claude-$id", SessionFileType, "") {
    /** short id of the session; changes once when a starting session gets its real id */
    @Volatile
    var id: String = id

    @Volatile
    var lastTitle: String = id

    init {
        isWritable = false
    }
}

class SessionEditorProvider : FileEditorProvider, DumbAware {
    override fun accept(project: Project, file: VirtualFile) = file is SessionFile
    override fun acceptRequiresReadAction() = false
    override fun getEditorTypeId() = "claude-session"
    override fun getPolicy() = FileEditorPolicy.HIDE_DEFAULT_EDITOR

    override fun createEditor(project: Project, file: VirtualFile): FileEditor =
        SessionEditor(project, file as SessionFile)
}

class SessionEditor(project: Project, private val file: SessionFile) : UserDataHolderBase(), FileEditor {
    private val host = SessionHost(project, this)

    init {
        SessionManager.get(project).editorCreated(file, host)
    }

    override fun getComponent(): JComponent = host
    override fun getPreferredFocusedComponent(): JComponent = host.focusTarget
    override fun getName() = "Claude"
    override fun getFile(): VirtualFile = file
    override fun setState(state: FileEditorState) {}
    override fun isModified() = false
    override fun isValid() = true
    override fun addPropertyChangeListener(listener: PropertyChangeListener) {}
    override fun removePropertyChangeListener(listener: PropertyChangeListener) {}
    override fun dispose() {}
}

/** Editor tab icon: the session's status (waiting / running), else the Claude icon. */
class SessionFileIconProvider : com.intellij.ide.FileIconProvider {
    override fun getIcon(file: VirtualFile, flags: Int, project: Project?): javax.swing.Icon? =
        (file as? SessionFile)?.let { f -> project?.let { SessionManager.get(it).tabIcon(f.id) } ?: CLAUDE_ICON }
}

/** Editor tab shows the session name from Claude Code, not the file name. */
class SessionTabTitleProvider : EditorTabTitleProvider {
    override fun getEditorTabTitle(project: Project, file: VirtualFile): String? =
        (file as? SessionFile)?.let { SessionManager.get(project).title(it.id) }
}
