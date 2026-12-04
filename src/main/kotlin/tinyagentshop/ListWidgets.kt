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
 * Every row starts at the left edge and the tree draws no expand arrows: the renderer indents by [rowPad]
 * and draws the chevrons itself, so rows never shift right of the visible area.
 */
internal class ListTreeUI : com.intellij.ui.tree.ui.DefaultTreeUI() {
    override fun getRowX(row: Int, depth: Int): Int = 0
}

/** No expand controls, no indent: see [ListTreeUI]. */
internal object FlatPainter : com.intellij.ui.tree.ui.Control.Painter {
    override fun getRendererOffset(control: com.intellij.ui.tree.ui.Control, depth: Int, leaf: Boolean) = 0
    override fun getControlOffset(control: com.intellij.ui.tree.ui.Control, depth: Int, leaf: Boolean) = -1
    override fun paint(
        c: Component, g: Graphics, x: Int, y: Int, width: Int, height: Int, control: com.intellij.ui.tree.ui.Control,
        depth: Int, leaf: Boolean, expanded: Boolean, selected: Boolean,
    ) {}
}

/** Toolbar "+": the button starts a session right away, the arrow next to it opens [menu]. */
internal class SplitNewAction(private val onClick: () -> Unit, private val menu: DefaultActionGroup) :
    DumbAwareAction("New Session", "New session in the project directory", AllIcons.General.Add), CustomComponentAction {

    override fun actionPerformed(e: AnActionEvent) = onClick()

    override fun createCustomComponent(presentation: Presentation, place: String): JComponent {
        val main = ActionButton(this, presentation, place, ActionToolbar.DEFAULT_MINIMUM_BUTTON_SIZE)
        lateinit var arrow: ActionButton
        val arrowAction = object : DumbAwareAction("More…", "More ways to create", AllIcons.General.ChevronDown) {
            override fun actionPerformed(e: AnActionEvent) {
                JBPopupFactory.getInstance()
                    .createActionGroupPopup(null, menu, e.dataContext, JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, true)
                    .showUnderneathOf(arrow)
            }
        }
        arrow = ActionButton(arrowAction, arrowAction.templatePresentation.clone(), place, JBUI.size(14, 22))
        return JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            add(main)
            add(arrow)
        }
    }
}
