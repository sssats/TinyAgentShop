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

/**
 * Drag and drop in the session list. A session goes into a folder (dropped on it, on one of its sessions or on its
 * "Show more"), or out of every folder (dropped on a section). A folder dropped between folders goes there, which is
 * how folders are ordered; dropped onto a folder it becomes its subfolder; on a section, it goes to the top level.
 */
internal class SessionListTransfer(
    private val tree: JTree,
    private val root: DefaultMutableTreeNode,
    private val store: SessionStore,
    private val manager: SessionManager,
    private val keyOf: (Any?) -> String?,
) : TransferHandler() {
    override fun getSourceActions(c: JComponent) = MOVE

    override fun createTransferable(c: JComponent): Transferable? =
        keyOf(tree.lastSelectedPathComponent)?.let { StringSelection(it) }

    /**
     * Where a dragged folder goes when dropped between rows: its new parent (null = top level) and the
     * folder it goes before (null = after the last one there). Null when the drop is onto a row.
     */
    private fun folderSlot(support: TransferSupport): Pair<String?, String?>? {
        val loc = support.dropLocation as? JTree.DropLocation ?: return null
        if (loc.childIndex < 0) return null
        val parent = loc.path?.lastPathComponent as? DefaultMutableTreeNode ?: return null
        val parentId = (parent as? FolderNode)?.folder?.id
        if (parent !== root && parent !is FolderNode) return null // between the sessions of a section
        val next = (loc.childIndex until parent.childCount).asSequence()
            .map { parent.getChildAt(it) }.firstOrNull { it is FolderNode } as? FolderNode
        return parentId to next?.folder?.id
    }

    private fun targetFolder(support: TransferSupport): String? {
        val loc = support.dropLocation as? JTree.DropLocation ?: return null
        // between rows: the group those rows belong to
        val path = loc.path ?: return null
        return when (val n = path.lastPathComponent) {
            is FolderNode -> n.folder.id
            is SessionNode -> store.folderOf(n.agent.sessionId)?.id
            is MoreNode -> (n.parent as? FolderNode)?.folder?.id
            else -> null // a directory section: out of any folder
        }
    }

    private fun payload(support: TransferSupport): String? =
        runCatching { support.transferable.getTransferData(DataFlavor.stringFlavor) as String }.getOrNull()

    override fun canImport(support: TransferSupport): Boolean {
        if (!support.isDrop || !support.isDataFlavorSupported(DataFlavor.stringFlavor)) return false
        val data = payload(support) ?: return false
        val target = targetFolder(support)
        if (data.startsWith(FOLDER_PREFIX)) {
            val id = data.removePrefix(FOLDER_PREFIX)
            val slot = folderSlot(support)
            val parent = slot?.first ?: if (slot == null) target else null
            return parent == null || !store.isInside(parent, id)
        }
        return data.startsWith(SESSION_PREFIX)
    }

    override fun importData(support: TransferSupport): Boolean {
        if (!canImport(support)) return false
        val data = payload(support) ?: return false
        val target = targetFolder(support)
        if (data.startsWith(SESSION_PREFIX)) {
            val a = manager.visibleAgents().find { it.sessionId == data.removePrefix(SESSION_PREFIX) } ?: return false
            manager.moveToFolder(a, target)
        } else {
            val f = store.folder(data.removePrefix(FOLDER_PREFIX)) ?: return false
            val slot = folderSlot(support)
            if (slot != null) manager.placeFolder(f, slot.first, slot.second) else manager.moveFolder(f, target)
        }
        return true
    }
}
