package tinyagentshop

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.RightAlignedToolbarAction
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ex.CustomComponentAction
import com.intellij.openapi.actionSystem.impl.ActionButton
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.impl.content.ToolWindowContentUi
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.tree.TreeUtil
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.FlowLayout
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import com.intellij.openapi.util.io.FileUtil
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DropMode
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTree
import javax.swing.TransferHandler
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeExpansionListener
import javax.swing.plaf.basic.BasicTreeUI
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreeCellRenderer

// ---- tree nodes ------------------------------------------------------------------------------------

/** What a group holds, summed up on its header: seen even when it is collapsed. */
internal class Summary(val waiting: Int, val running: Int, val last: Long) {
    companion object {
        fun of(store: SessionStore, list: List<Agent>): Summary {
            val active = list.filterNot { store.isArchived(it.sessionId) }
            return Summary(
                active.count { it.kind == Status.WAITING },
                active.count { it.kind == Status.RUNNING || it.kind == Status.STARTING },
                list.maxOfOrNull { it.lastActivity } ?: 0L,
            )
        }
    }
}

/** A user folder: a section at the top level, a folder row inside another folder. [open]: its rows are shown. */
internal class FolderNode(val folder: FolderEntry, val total: Int, val sum: Summary, val open: Boolean) :
    DefaultMutableTreeNode(folder)

/** A directory section: the project (sessions in no folder) or another directory. [cwd] null: temporary directories. */
internal class SectionNode(
    val key: String, val label: String, val tip: String?, val cwd: String?, val sum: Summary, val open: Boolean,
) : DefaultMutableTreeNode(label)

internal class SessionNode(val agent: Agent, val folderTag: String?) : DefaultMutableTreeNode(agent)
/** "Show more" / "Show less" under a group that holds more than [ListLayout.GROUP_LIMIT] sessions. */
internal class MoreNode(val key: String, val hidden: Int) : DefaultMutableTreeNode(key)

internal val HOVER_COLOR = com.intellij.ui.JBColor(Color(0xE3E5E9), Color(0x393B40))

/** How long a session just archived stays in the list, checked. */
internal const val ARCHIVE_LINGER_MS = 1200

internal const val SESSION_PREFIX = "session:"
internal const val FOLDER_PREFIX = "folder:"

/** Empty space between two top-level groups: not selectable, skipped by the arrow keys. */
internal class SpacerNode : DefaultMutableTreeNode()

/** Height of a [SpacerNode] row. */
internal const val GROUP_GAP = 10

/**
 * Left padding of a row's content: sections sit flush left, a group's sessions line up with its name,
 * every subfolder level adds one step.
 */
internal fun rowPad(node: DefaultMutableTreeNode?): Int {
    if (node == null) return 0
    val level = node.level - 1 // 0 = a section (the hidden root is level 0)
    val flat = if (node is SessionNode || node is MoreNode) level - 1 else level
    return JBUI.scale(8) + maxOf(0, flat) * JBUI.scale(18)
}
