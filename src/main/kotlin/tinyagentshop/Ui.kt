package tinyagentshop

import com.intellij.icons.AllIcons
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JList

// ---- status icons ---------------------------------------------------------------------------------

private val GRAY = JBColor(0x8C8F96, 0x8C8F96)
private val HALO = JBColor(0xF6E1BF, 0x5C4526)

private abstract class SmallIcon : Icon {
    override fun getIconWidth() = JBUI.scale(16)
    override fun getIconHeight() = JBUI.scale(16)
    final override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.translate(x, y)
            val s = JBUI.scale(1f)
            g2.scale(s.toDouble(), s.toDouble())
            paint(g2)
        } finally {
            g2.dispose()
        }
    }
    abstract fun paint(g: Graphics2D)
}

private object WaitingIcon : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = HALO; g.fillOval(2, 2, 12, 12)
        g.color = WAITING_COLOR; g.fillOval(4, 4, 8, 8)
    }
}

private object IdleIcon : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = GRAY; g.stroke = BasicStroke(1.4f); g.drawOval(4, 4, 8, 8)
    }
}

private object StoppedIcon : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = GRAY; g.fillRoundRect(4, 4, 8, 8, 2, 2)
    }
}

fun statusIcon(s: Status): Icon = when (s) {
    Status.WAITING -> WaitingIcon
    Status.RUNNING, Status.STARTING -> AnimatedIcon.Default.INSTANCE
    Status.IDLE -> IdleIcon
    Status.STOPPED -> StoppedIcon
    Status.DONE -> AllIcons.Actions.Checked
    Status.SAVED -> SavedIcon
}

/** A saved conversation with no process: a faint dot. */
private object SavedIcon : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = GRAY; g.fillOval(6, 6, 4, 4)
    }
}

fun ago(ms: Long): String {
    val m = ((System.currentTimeMillis() - ms) / 60_000).coerceAtLeast(0)
    return when {
        m < 1 -> "now"
        m < 60 -> "${m}m"
        m < 1440 -> "${m / 60}h"
        else -> "${m / 1440}d"
    }
}

// ---- New session dialog ----------------------------------------------------------------------------

class FolderChoice(val id: String?, private val label: String) {
    override fun toString() = label
}

class NewSessionDialog(project: Project, folders: List<FolderChoice>, folderId: String?, dir: String) : DialogWrapper(project) {
    private val nameField = JBTextField().apply { emptyText.text = "Empty: Claude names it from the first prompt" }
    private val folderBox = ComboBox(folders.toTypedArray()).apply {
        selectedItem = folders.find { it.id == folderId } ?: folders.first()
    }
    private val dirField = TextFieldWithBrowseButton().apply {
        text = dir
        addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle("Working Directory"))
    }
    private val worktreeBox = JBCheckBox("Run in a new git worktree")
    private val worktreeField = JBTextField().apply {
        emptyText.text = "Worktree / branch name (empty: generated)"
        isEnabled = false
    }

    init {
        title = "New Claude Session"
        worktreeBox.addItemListener { worktreeField.isEnabled = worktreeBox.isSelected }
        init()
    }

    val sessionName get() = nameField.text.trim().ifEmpty { null }
    val folder get() = (folderBox.selectedItem as? FolderChoice)?.id
    val directory get() = dirField.text.trim()
    /** null = no worktree, "" = generated name */
    val worktree get() = if (worktreeBox.isSelected) worktreeField.text.trim() else null

    override fun getPreferredFocusedComponent(): JComponent = nameField

    override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent("Name:", nameField)
        .addLabeledComponent("Folder:", folderBox)
        .addLabeledComponent("Directory:", dirField)
        .addComponent(worktreeBox)
        .addLabeledComponent("Worktree:", worktreeField)
        .panel.apply { preferredSize = JBUI.size(460, preferredSize.height) }
}

/** Toolbar "Show archived": an archive box. */
val ARCHIVE_ICON: Icon = object : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = JBColor(0x6C707E, 0xCED0D6)
        g.stroke = BasicStroke(1.2f)
        g.drawRoundRect(2, 3, 12, 3, 1, 1)
        g.drawPolyline(intArrayOf(3, 3, 13, 13), intArrayOf(6, 13, 13, 6), 4)
        g.drawLine(6, 9, 10, 9)
    }
}

/** Tool window home tab: a house. */
val HOME_ICON: Icon = object : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = JBColor(0x6C707E, 0xCED0D6)
        g.stroke = BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.drawPolyline(intArrayOf(2, 8, 14), intArrayOf(8, 3, 8), 3)
        g.drawPolyline(intArrayOf(4, 4, 7, 7, 9, 9, 12, 12), intArrayOf(7, 13, 13, 10, 10, 13, 13, 7), 8)
    }
}

/** A session open somewhere else (Air, another terminal): a screen with an arrow out. */
val ELSEWHERE_ICON: Icon = object : SmallIcon() {
    override fun paint(g: Graphics2D) {
        g.color = JBColor(0x818594, 0x868A91)
        g.stroke = BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.drawRoundRect(2, 3, 9, 7, 2, 2)
        g.drawLine(5, 13, 8, 13)
        g.drawLine(6, 10, 6, 13)
        g.drawLine(10, 9, 14, 5)
        g.drawPolyline(intArrayOf(11, 14, 14), intArrayOf(5, 5, 8), 3)
    }
}

/** Separator colour for section headers that carry a meaning. */
val RUNNING_COLOR: Color = JBColor(0x3574F0, 0x7AA4F9)
