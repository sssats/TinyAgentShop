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
import java.awt.event.InputEvent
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
import javax.swing.tree.TreePath
import javax.swing.KeyStroke
import com.intellij.openapi.actionSystem.CustomShortcutSet

class SessionsToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val manager = SessionManager.get(project)
        val panel = SessionsPanel(project)
        // No "Agent Shop:" label and no "Sessions" tab: the first tab is a pinned home icon, the way back to the list.
        toolWindow.component.putClientProperty(ToolWindowContentUi.HIDE_ID_LABEL, "true")
        val content = ContentFactory.getInstance().createContent(panel, "", false).apply {
            isCloseable = false
            icon = HOME_ICON
            putUserData(ToolWindow.SHOW_CONTENT_ICON, true)
            description = "All sessions"
            isPinnable = true
            isPinned = true
        }
        content.putUserData(PANEL, panel)
        toolWindow.contentManager.addContent(content)
        toolWindow.contentManager.addContentManagerListener(manager.contentListener)
        // Alone, the list has no tab strip and the header would be empty: name it. With sessions open it is the house tab.
        fun nameHome() {
            content.displayName = if (toolWindow.contentManager.contentCount > 1) "" else "Agent Shop"
        }
        toolWindow.contentManager.addContentManagerListener(object : com.intellij.ui.content.ContentManagerListener {
            override fun contentAdded(event: com.intellij.ui.content.ContentManagerEvent) = nameHome()
            override fun contentRemoved(event: com.intellij.ui.content.ContentManagerEvent) = nameHome()
        })
        nameHome()
        toolWindow.setTitleActions(listOf(
            MoveSessionTabAction(fromEditor = false),
            RenameSessionTabAction(fromEditor = false),
            ReattachSessionTabAction(fromEditor = false),
            ShowInListSessionTabAction(fromEditor = false),
        ))
        manager.addListener(content) { panel.rebuild() }
        panel.rebuild()
    }
}

private val PANEL = com.intellij.openapi.util.Key.create<SessionsPanel>("tinyagentshop.panel")

/** Shows the session list (the home tab of the tool window) with the session [id] selected. */
fun revealInList(project: Project, id: String) {
    val tw = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
    val sid = SessionManager.get(project).agent(id)?.sessionId ?: return
    tw.activate({
        val home = tw.contentManager.contents.firstOrNull { it.getUserData(PANEL) != null } ?: return@activate
        tw.contentManager.setSelectedContent(home, true)
        home.getUserData(PANEL)?.reveal(sid)
    }, true)
}

class RestoreSessionsActivity : ProjectActivity {
    /** Starts the manager: its first successful refresh restores the tabs of the last run. */
    override suspend fun execute(project: Project) {
        SessionManager.get(project)
    }
}

private class SessionsPanel(private val project: Project) : SimpleToolWindowPanel(true, true) {
    private val manager = SessionManager.get(project)
    private val store = SessionStore.get(project)
    private val root = DefaultMutableTreeNode()
    private val model = DefaultTreeModel(root)
    private val tree = Tree(model)
    private var hoverRow = -1
    private var rebuilding = false

    /** Search text: filters the list on the client (see [ListLayout]); "" = no search. */
    private var query = ""

    private val searchField = object : com.intellij.ui.SearchTextField(false) {
        // Esc in the field and its clear button both end the search
        override fun onFieldCleared() = closeSearch()
    }.apply {
        isVisible = false
        textEditor.emptyText.text = "Search sessions and folders"
        border = JBUI.Borders.empty(2, 6, 4, 6)
        addDocumentListener(object : com.intellij.ui.DocumentAdapter() {
            override fun textChanged(e: javax.swing.event.DocumentEvent) {
                query = text.trim()
                rebuild()
            }
        })
        textEditor.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                when (e.keyCode) {
                    KeyEvent.VK_ESCAPE -> { closeSearch(); e.consume() }
                    KeyEvent.VK_DOWN, KeyEvent.VK_ENTER -> { // into the results: the first session found
                        val row = (0 until tree.rowCount).firstOrNull { tree.getPathForRow(it)?.lastPathComponent is SessionNode }
                        if (row != null) {
                            tree.setSelectionRow(row)
                            tree.scrollRowToVisible(row)
                            if (e.keyCode == KeyEvent.VK_ENTER) selectedSession()?.let { manager.open(it.id) }
                            else tree.requestFocusInWindow()
                        }
                        e.consume()
                    }
                }
            }
        })
    }

    /** the folder / section row the left button went down on, -1 if none */
    private var pressedRow = -1

    init {
        tree.isRootVisible = false
        tree.showsRootHandles = false // sections show their chevron after the name, as in the Claude app
        tree.rowHeight = 0 // rows size themselves: 28 px, a gap between groups less
        // the gap between groups is never selected (a click on it changes nothing)
        tree.selectionModel = object : javax.swing.tree.DefaultTreeSelectionModel() {
            override fun setSelectionPaths(paths: Array<TreePath>?) {
                val kept = paths?.filterNot { it.lastPathComponent is SpacerNode }
                if (!paths.isNullOrEmpty() && kept.isNullOrEmpty()) return
                super.setSelectionPaths(kept?.toTypedArray())
            }

            override fun addSelectionPaths(paths: Array<TreePath>?) =
                super.addSelectionPaths(paths?.filterNot { it.lastPathComponent is SpacerNode }?.toTypedArray())
        }
        // Collapsing is ours: a closed section simply has no child rows (the IDE tree would not collapse
        // these rows on request), and the whole tree is always expanded. [toggle] flips a group on one click.
        tree.toggleClickCount = 0
        tree.putClientProperty(com.intellij.ui.tree.ui.Control.Painter.KEY, FlatPainter)
        // the IDE tree opens nodes by itself; here only the user (and the saved state) opens sections
        tree.putClientProperty(com.intellij.ui.tree.ui.DefaultTreeUI.AUTO_EXPAND_ALLOWED, false)
        tightIndent()
        tree.selectionModel.selectionMode = javax.swing.tree.TreeSelectionModel.SINGLE_TREE_SELECTION
        tree.cellRenderer = RowRenderer()
        tree.putClientProperty(AnimatedIcon.ANIMATION_IN_RENDERER_ALLOWED, true)
        val mouse = object : MouseAdapter() {
            override fun mouseMoved(e: MouseEvent) = setHover(rowAt(e))
            override fun mouseExited(e: MouseEvent) = setHover(-1)
            override fun mousePressed(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1) return
                (tree.getPathForRow(rowAt(e))?.lastPathComponent as? MoreNode)?.let { toggleMore(it); e.consume(); return }
                val node = tree.getPathForRow(rowAt(e))?.lastPathComponent
                pressedRow = -1
                if (!inActionZone(e)) {
                    if (node is FolderNode || node is SectionNode) pressedRow = rowAt(e)
                    return
                }
                when {
                    node is SessionNode -> if (node.agent.kind != Status.STARTING) toggleArchived(node.agent)
                    node is FolderNode -> quickNew(node.folder.id)
                    node is SectionNode && node.cwd != null -> quickNewIn(node.cwd)
                    else -> return
                }
                e.consume()
            }

            // A section or folder opens and closes on every release over the row it was pressed on: a quick second
            // click is not lost as a "double click", a press that moves a little still counts (mouseClicked drops
            // both), and a drag (released elsewhere, or taken over by drag and drop) does not toggle.
            override fun mouseReleased(e: MouseEvent) {
                val row = pressedRow
                pressedRow = -1
                if (e.button != MouseEvent.BUTTON1 || row < 0 || rowAt(e) != row || inActionZone(e)) return
                val node = tree.getPathForRow(row)?.lastPathComponent
                if (node is FolderNode || node is SectionNode) toggle(node)
            }

            override fun mouseClicked(e: MouseEvent) {
                if (e.isConsumed || inActionZone(e) || e.button != MouseEvent.BUTTON1) return
                val path = rowAt(e).takeIf { it >= 0 }?.let { tree.getPathForRow(it) } ?: return
                if (path.lastPathComponent is SessionNode && e.clickCount == 2) selectedSession()?.let { manager.open(it.id) }
            }
        }
        tree.addMouseListener(mouse)
        tree.addMouseMotionListener(mouse)
        // Keys are actions on the tree itself: they win over the IDE keymap and the tree's own bindings.
        // Up / Down: every row, over the gaps. Left: close the group, or from inside it go to its header.
        // Right: open the group, or step into it. Enter: open a session, toggle a group or "Show more".
        keyAction(KeyEvent.VK_UP) { step(-1) }
        keyAction(KeyEvent.VK_DOWN) { step(1) }
        keyAction(KeyEvent.VK_LEFT) { left() }
        keyAction(KeyEvent.VK_RIGHT) { right() }
        keyAction(KeyEvent.VK_ENTER) { enter() }
        keyAction(KeyEvent.VK_DELETE) {
            when (val node = tree.lastSelectedPathComponent) {
                is FolderNode -> confirmDeleteFolder(node.folder)
                is SessionNode -> node.agent.takeIf { it.background && it.kind != Status.STARTING }?.let { confirmDelete(it) }
            }
        }
        keyAction(KeyEvent.VK_DELETE, InputEvent.CTRL_DOWN_MASK) {
            selectedSession()?.takeIf { it.kind != Status.STARTING }?.let { toggleArchived(it) }
        }
        keyAction(KeyEvent.VK_F2) { renameSelected() }
        keyAction(KeyEvent.VK_ESCAPE) { if (searchField.isVisible) closeSearch() }
        tree.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = TreeUtil.invalidateCacheAndRepaint(tree.ui)
        })
        tree.addPropertyChangeListener("UI") {
            if (tree.ui !is ListTreeUI) tree.setUI(ListTreeUI()) // fires "UI" again, then this is a no-op
            tightIndent()
        }
        tree.setUI(ListTreeUI())
        setupDnd()
        PopupHandler.installPopupMenu(tree, contextMenu(), "ClaudeSessionsPopup")

        val toolbar = ActionManager.getInstance().createActionToolbar("ClaudeSessionsToolbar", toolbarActions(), true)
        toolbar.targetComponent = tree
        setToolbar(toolbar.component)
        setContent(JPanel(BorderLayout()).apply {
            add(searchField, BorderLayout.NORTH)
            add(ScrollPaneFactory.createScrollPane(tree, true).apply {
                horizontalScrollBarPolicy = javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            }, BorderLayout.CENTER)
        })
        // Esc in the search field ends the search (the field's own Esc would only clear the text)
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = closeSearch()
        }.registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)), searchField.textEditor)
        // Ctrl+F (Find) in the list opens the search
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = openSearch()
        }.registerCustomShortcutSet(com.intellij.openapi.actionSystem.CommonShortcuts.getFind(), this)
    }

    // ---- building the tree (variant D: as in the Claude app) -----------------------------------------

    /** What was selected when the search opened: selected again when it closes, if nothing else was picked. */
    private var beforeSearch: String? = null

    /** Shows the search field and puts the cursor in it. */
    private fun openSearch() {
        if (!searchField.isVisible) beforeSearch = keyOf(tree.lastSelectedPathComponent)
        searchField.isVisible = true
        revalidate()
        searchField.textEditor.selectAll()
        searchField.textEditor.requestFocusInWindow()
    }

    /** Hides the search field; the full list comes back. */
    private fun closeSearch() {
        val picked = selectedSession()
        searchField.isVisible = false
        if (searchField.text.isNotEmpty()) searchField.text = "" // rebuilds through the listener
        revalidate()
        // a session picked from the results stays selected (its groups open); else what was selected before
        if (picked != null) reveal(picked.sessionId)
        else beforeSearch?.let { key -> TreeUtil.treeNodeTraverser(root).find { keyOf(it) == key } }
            ?.let { tree.selectionPath = TreePath((it as DefaultMutableTreeNode).path) }
        beforeSearch = null
        tree.requestFocusInWindow()
    }

    /** Sessions just archived by a click: still listed for [ARCHIVE_LINGER_MS]. */
    private val lingering = mutableSetOf<String>()

    /** Group key -> sessions opened past [ListLayout.GROUP_LIMIT] by "Show more" (20 a click); forgotten on restart. */
    private val extra = mutableMapOf<String, Int>()

    /** A session shown by "Show in Session List": listed even when archived and hidden, until another is shown. */
    private var revealed: String? = null

    /**
     * Shows the session [sessionId] in the list: opens the groups it is in (and "Show more" when it is past the
     * limit), selects its row and scrolls to it.
     */
    fun reveal(sessionId: String) {
        val a = manager.visibleAgents().find { it.sessionId == sessionId } ?: return
        revealed = sessionId
        val layout = ListLayout(store, project.basePath)
        val folder = store.folderOf(sessionId)
        val group = when {
            folder != null -> "folder:${folder.id}"
            layout.isInProject(a) -> ListLayout.PROJECT_KEY
            layout.isTemp(a.cwd) -> "dir:${ListLayout.TEMP_KEY}"
            else -> "dir:${a.cwd}"
        }
        var f = folder
        while (f != null) {
            store.state.expanded["folder:${f.id}"] = true
            f = store.folder(f.parentId)
        }
        store.state.expanded[group] = true
        rebuild()
        while (find(sessionId) == null) { // past the limit: "Show more" until it is listed
            val more = (extra[group] ?: 0) + ListLayout.MORE_STEP
            if (more > manager.visibleAgents().size) break
            extra[group] = more
            rebuild()
        }
        val node = find(sessionId) ?: return
        val path = TreePath(node.path)
        tree.selectionPath = path
        tree.scrollPathToVisible(path)
        tree.requestFocusInWindow()
    }

    private fun find(sessionId: String): SessionNode? =
        TreeUtil.treeNodeTraverser(root).find { (it as? SessionNode)?.agent?.sessionId == sessionId } as? SessionNode

    /**
     * Sections, top to bottom: the user's folders (in their order), the project (its sessions in no folder),
     * then every other directory. A session shows in exactly one place, whatever it is doing.
     */
    fun rebuild() {
        rebuilding = true
        try {
            val selected = keyOf(tree.lastSelectedPathComponent)
            root.removeAllChildren()
            ListLayout(store, project.basePath, extra, keep = lingering + listOfNotNull(revealed), query = query).build(manager.visibleAgents())
                .forEachIndexed { i, g ->
                    if (i > 0) root.add(SpacerNode())
                    addGroup(root, g)
                }
            model.reload()
            tree.emptyText.text = if (query.isNotEmpty()) "Nothing found" else "No sessions yet"
            TreeUtil.expandAll(tree) // closed groups have no rows: everything else is always open
            if (selected != null) {
                TreeUtil.treeNodeTraverser(root).find { keyOf(it) == selected }
                    ?.let { tree.selectionPath = TreePath((it as DefaultMutableTreeNode).path) }
            }
        } finally {
            rebuilding = false
        }
    }

    /** A group of [ListLayout] as tree nodes: subfolders, then its sessions, then "Show more" / "Show less". */
    private fun addGroup(parent: DefaultMutableTreeNode, g: LayoutGroup) {
        val sum = Summary.of(store, g.members)
        val node = if (g.folder != null) FolderNode(g.folder, g.members.size, sum, g.open)
        else SectionNode(g.key, g.label, g.tip, g.cwd, sum, g.open)
        g.subgroups.forEach { addGroup(node, it) }
        g.rows.forEach { node.add(SessionNode(it.agent, it.tag)) }
        g.more?.let { node.add(MoreNode(g.key, it)) }
        parent.add(node)
    }

    private fun keyAction(key: Int, modifiers: Int = 0, run: () -> Unit) {
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = run()
        }.registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(key, modifiers)), tree)
    }

    private fun selectedRow(): Int = tree.selectionRows?.minOrNull() ?: -1

    private fun selectRow(row: Int) {
        tree.setSelectionRow(row)
        tree.scrollRowToVisible(row)
    }

    /** The next row up or down, over the gaps between groups; from nothing selected, the first row. */
    private fun step(dir: Int) {
        var row = selectedRow().let { if (it < 0) (if (dir > 0) -1 else tree.rowCount) else it } + dir
        while (row in 0 until tree.rowCount && tree.getPathForRow(row)?.lastPathComponent is SpacerNode) row += dir
        if (row in 0 until tree.rowCount) selectRow(row)
    }

    private fun isOpenGroup(node: Any?) = (node as? FolderNode)?.open ?: (node as? SectionNode)?.open

    /** Left: an open group closes; anything else goes to the header of the group it is in. */
    private fun left() {
        val node = tree.lastSelectedPathComponent as? DefaultMutableTreeNode ?: return step(1)
        if (isOpenGroup(node) == true) return toggle(node)
        val parent = node.parent as? DefaultMutableTreeNode ?: return
        if (parent === root) return
        selectRow(tree.getRowForPath(TreePath(parent.path)))
    }

    /** Right: a closed group opens; an open one steps to its first row. */
    private fun right() {
        val node = tree.lastSelectedPathComponent ?: return step(1)
        when (isOpenGroup(node)) {
            false -> toggle(node)
            true -> if ((node as DefaultMutableTreeNode).childCount > 0) step(1)
            null -> {}
        }
    }

    private fun enter() {
        when (val node = tree.lastSelectedPathComponent) {
            is MoreNode -> toggleMore(node)
            is SessionNode -> manager.open(node.agent.id)
            is FolderNode, is SectionNode -> toggle(node)
        }
    }

    /** F2: rename the selected session or folder. */
    private fun renameSelected() {
        when (val node = tree.lastSelectedPathComponent) {
            is SessionNode -> manager.renameInteractive(node.agent.id)
            is FolderNode -> renameFolder(node.folder)
        }
    }

    private fun renameFolder(f: FolderEntry) {
        Messages.showInputDialog(project, "Folder name:", "Rename Folder", null, f.name, null)
            ?.trim()?.takeIf { it.isNotEmpty() }?.let { f.name = it; manager.changed() }
    }

    /** Opens or closes a section or folder: remembered, then the list is rebuilt with or without its rows. */
    private fun toggle(node: Any?) {
        val key = groupKey(node) ?: return
        val open = (node as? FolderNode)?.open ?: (node as? SectionNode)?.open ?: return
        store.state.expanded[key] = !open
        rebuild()
    }

    /**
     * Archives or unarchives. A session just archived stays in the list for a moment, checked, so the click is seen
     * (and can be undone with a second one) before it goes.
     */
    private fun toggleArchived(a: Agent) {
        val archive = !store.isArchived(a.sessionId)
        if (revealed == a.sessionId) revealed = null
        // before setArchived: it rebuilds the list right away
        if (archive && !store.state.showArchived) lingering += a.sessionId else lingering -= a.sessionId
        manager.setArchived(a, archive)
        if (a.sessionId !in lingering) return
        javax.swing.Timer(ARCHIVE_LINGER_MS) {
            if (lingering.remove(a.sessionId)) rebuild()
        }.apply { isRepeats = false }.start()
    }

    private fun toggleMore(node: MoreNode) {
        if (node.hidden > 0) extra[node.key] = (extra[node.key] ?: 0) + ListLayout.MORE_STEP else extra -= node.key
        rebuild()
    }

    private fun groupKey(node: Any?): String? = when (node) {
        is FolderNode -> "folder:${node.folder.id}"
        is SectionNode -> node.key
        else -> null
    }

    private fun keyOf(node: Any?): String? = when (node) {
        is SessionNode -> SESSION_PREFIX + node.agent.sessionId
        is FolderNode -> FOLDER_PREFIX + node.folder.id
        is SectionNode -> "section:" + node.key
        else -> null
    }

    private fun selectedSession(): Agent? = (tree.lastSelectedPathComponent as? SessionNode)?.agent
    private fun selectedFolder(): FolderEntry? = when (val n = tree.lastSelectedPathComponent) {
        is FolderNode -> n.folder
        is SessionNode -> store.folderOf(n.agent.sessionId)
        else -> null
    }

    // ---- hover + right-hand action zone (archive checkbox / "+" on folders) -------------------------

    /** Small child indent: the list reads as a list, not as a deep tree. */
    private fun tightIndent() {
        (tree.ui as? BasicTreeUI)?.let {
            it.leftChildIndent = JBUI.scale(5)
            it.rightChildIndent = JBUI.scale(9)
        }
    }

    private fun rowAt(e: MouseEvent): Int {
        val row = tree.getClosestRowForLocation(e.x, e.y)
        val b = tree.getRowBounds(row) ?: return -1
        return if (e.y in b.y until b.y + b.height) row else -1
    }

    private fun inActionZone(e: MouseEvent): Boolean {
        val row = rowAt(e)
        if (row < 0) return false
        val b = tree.getRowBounds(row) ?: return false
        val edge = b.x + b.width - JBUI.scale(10) // the row's right padding
        return e.x >= edge - JBUI.scale(22) && e.x <= edge + JBUI.scale(4)
    }

    private fun setHover(hovered: Int) {
        val row = hovered.takeUnless { tree.getPathForRow(it)?.lastPathComponent is SpacerNode } ?: -1
        if (row == hoverRow) return
        hoverRow = row
        tree.repaint()
    }

    private inner class RowRenderer : TreeCellRenderer {
        private val left = SimpleColoredComponent().apply { isOpaque = false; ipad = JBUI.insets(0, 0, 0, 4) }
        private val time = JBLabel().apply { foreground = UIUtil.getContextHelpForeground() }
        private val check = JBCheckBox().apply { isOpaque = false; border = JBUI.Borders.empty() }
        private val plus = JBLabel(AllIcons.General.Add).apply { toolTipText = "New session here" }
        private val badge = JBLabel().apply { foreground = WAITING_COLOR }
        private val away = JBLabel(ELSEWHERE_ICON)
        private val right = JPanel(GridBagLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.emptyRight(6)
            val c = GridBagConstraints().apply { anchor = GridBagConstraints.CENTER; insets = JBUI.insetsLeft(6) }
            add(badge, c); add(away, c); add(time, c); add(check, c); add(plus, c)
        }
        private var hoverBackground = false
        private val panel = object : JPanel(BorderLayout()) {
            override fun paintComponent(g: Graphics) {
                if (hoverBackground) {
                    val g2 = g.create() as Graphics2D
                    try {
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                        g2.color = HOVER_COLOR
                        val arc = JBUI.scale(6)
                        g2.fillRoundRect(0, JBUI.scale(1), width, height - JBUI.scale(2), arc, arc)
                    } finally {
                        g2.dispose()
                    }
                }
                super.paintComponent(g)
            }
        }.apply {
            isOpaque = false
            add(left, BorderLayout.CENTER)
            add(right, BorderLayout.EAST)
        }

        private val gap = JPanel().apply { isOpaque = false }

        /** [text] with every occurrence of the search text highlighted. */
        private fun appendFound(text: String, attrs: SimpleTextAttributes) {
            var from = 0
            if (query.isNotEmpty()) {
                val found = SimpleTextAttributes(attrs.bgColor, attrs.fgColor, null, attrs.style or SimpleTextAttributes.STYLE_SEARCH_MATCH)
                while (true) {
                    val at = text.indexOf(query, from, ignoreCase = true)
                    if (at < 0) break
                    if (at > from) left.append(text.substring(from, at), attrs)
                    left.append(text.substring(at, at + query.length), found)
                    from = at + query.length
                }
            }
            if (from < text.length) left.append(text.substring(from), attrs)
        }

        override fun getTreeCellRendererComponent(
            tree: JTree, value: Any?, selected: Boolean, expanded: Boolean, leaf: Boolean, row: Int, hasFocus: Boolean,
        ): Component {
            if (value is SpacerNode) return gap.apply { preferredSize = Dimension(1, JBUI.scale(GROUP_GAP)) }
            left.clear()
            left.icon = null
            left.isIconOnTheRight = false
            left.toolTipText = null
            time.text = ""
            badge.text = ""
            badge.icon = null
            check.isVisible = false
            plus.isVisible = false
            away.isVisible = false
            val hovered = row == hoverRow
            hoverBackground = hovered && !selected
            val fg = if (selected && tree.hasFocus()) UIUtil.getTreeSelectionForeground(true) else UIUtil.getTreeForeground()
            left.foreground = fg

            /** A group header: a section (top level, Claude app style) or a subfolder row. */
            fun header(label: String, top: Boolean, count: Int?, sum: Summary, canAdd: Boolean, tip: String?, open: Boolean) {
                if (top) {
                    // name, then a chevron after it
                    val color = if (selected && tree.hasFocus()) fg else UIUtil.getContextHelpForeground()
                    appendFound(label, SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, color))
                    left.icon = if (open) AllIcons.General.ChevronDown else AllIcons.General.ChevronRight
                    left.isIconOnTheRight = true
                } else { // a subfolder: the tree draws no arrows, so the chevron leads the row
                    left.icon = if (open) AllIcons.General.ChevronDown else AllIcons.General.ChevronRight
                    appendFound(label, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                    count?.let { left.append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
                }
                left.toolTipText = tip
                // what's going on inside, while it is collapsed
                if (!open && !hovered) {
                    if (sum.waiting > 0) badge.text = "● ${sum.waiting}"
                    else if (sum.running > 0) badge.icon = statusIcon(Status.RUNNING)
                }
                plus.isVisible = hovered && canAdd
                if (!plus.isVisible && sum.last > 0) time.text = ago(sum.last)
            }

            when (value) {
                is SectionNode -> header(value.label, true, null, value.sum, value.cwd != null, value.tip, value.open)
                is FolderNode -> header(value.folder.name, value.parent === root, value.total, value.sum, true,
                    store.folderPath(value.folder.id), value.open)
                is MoreNode -> {
                    left.append(if (value.hidden > 0) "Show more" else "Show less",
                        SimpleTextAttributes(SimpleTextAttributes.STYLE_SMALLER, JBUI.CurrentTheme.Link.Foreground.ENABLED))
                }
                is SessionNode -> {
                    val a = value.agent
                    // quiet list: no icon column on the left; waiting / running show on the right (the time replaces it on hover)
                    if (!hovered && (a.kind == Status.WAITING || a.kind == Status.RUNNING)) badge.icon = statusIcon(a.kind)
                    val archived = store.isArchived(a.sessionId)
                    appendFound(a.title, if (archived) SimpleTextAttributes.GRAYED_ATTRIBUTES else SimpleTextAttributes.REGULAR_ATTRIBUTES)
                    val where = when {
                        !a.openElsewhere -> null
                        a.elsewhereInAir -> "open in Air"
                        else -> "open in another terminal" + (a.elsewherePid?.takeIf { it > 0 }?.let { " (pid $it)" } ?: "")
                    }
                    // open somewhere else: it cannot be attached here. An icon on the right; the time takes its place on hover
                    away.isVisible = where != null && !hovered
                    away.toolTipText = where?.let { "${it.replaceFirstChar(Char::uppercase)}: close it there to open it here" }
                    left.toolTipText = listOfNotNull(
                        a.title, a.kind.label, where, value.folderTag, a.branch?.let { "⎇ $it" }, a.cwd, a.id,
                    ).joinToString(" · ")
                    val starting = a.kind == Status.STARTING
                    time.text = when {
                        starting -> "starting…"
                        hovered -> ago(a.lastActivity)
                        else -> ""
                    }
                    check.isSelected = archived
                    check.isVisible = !starting && (hovered || archived)
                    check.toolTipText = if (archived) "Unarchive" else "Archive"
                }
            }
            // indent the content; stretch the row to the visible width, so the time and checkbox sit on the right edge
            panel.border = JBUI.Borders.emptyLeft(rowPad(value as? DefaultMutableTreeNode))
            panel.preferredSize = null
            val natural = panel.preferredSize
            // never wider than the panel: a long title is cut, the right side (status, time, checkbox) stays visible
            val width = (tree.visibleRect.width - tree.insets.left - JBUI.scale(4)).takeIf { it > 0 } ?: natural.width
            panel.preferredSize = Dimension(width, maxOf(natural.height, JBUI.scale(28)))
            return panel
        }
    }

    // ---- drag & drop: sessions and folders onto folders (or the top level) --------------------------

    private fun setupDnd() {
        tree.dragEnabled = true
        // ON: into a folder (or a session's folder); INSERT, near a row's top or bottom edge: a folder goes between
        // folders there, which is how folders are ordered
        tree.dropMode = DropMode.ON_OR_INSERT
        tree.transferHandler = SessionListTransfer(tree, root, store, manager, ::keyOf)
    }

    // ---- actions --------------------------------------------------------------------------------------

    private fun quickNew(folderId: String?) {
        val dir = project.basePath ?: return
        manager.createSession(null, dir, folderId)
    }

    /** "+" on a directory section: a new session in that directory, in no folder. */
    private fun quickNewIn(cwd: String) = manager.createSession(null, cwd, null)

    private fun dialogNew(dirOverride: String? = null) {
        val choices = listOf(FolderChoice(null, "(no folder)")) +
            store.state.folders.map { FolderChoice(it.id, store.folderPath(it.id)) }.sortedBy { it.toString() }
        val d = NewSessionDialog(project, choices, selectedFolder()?.id, dirOverride ?: project.basePath ?: "")
        if (!d.showAndGet()) return
        if (d.directory.isBlank()) return
        manager.createSession(d.sessionName, d.directory, d.folder, d.worktree)
    }

    private fun newFolder(parentId: String?) {
        val name = Messages.showInputDialog(project, "Folder name:", "New Folder", null, "", null)
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return
        manager.addFolder(name, parentId)
    }

    /** Deleting a folder asks first: its subfolders and sessions move up one level, nothing else is deleted. */
    private fun confirmDeleteFolder(f: FolderEntry) {
        val where = store.folder(f.parentId)?.let { "\"${it.name}\"" } ?: "the top level"
        val ok = Messages.showYesNoDialog(
            project,
            "Delete folder \"${f.name}\"?\nIts subfolders and sessions move to $where. No session is deleted.",
            "Delete Folder", null,
        ) == Messages.YES
        if (ok) manager.deleteFolder(f)
    }

    private fun confirmDelete(a: Agent) {
        val ok = Messages.showYesNoDialog(
            project,
            "Delete \"${a.title}\"?\nIt leaves the background list (and its worktree, if any). The conversation stays available via claude --resume.",
            "Delete Session", null,
        ) == Messages.YES
        if (ok) manager.delete(a.id)
    }

    private fun toolbarActions(): DefaultActionGroup {
        val more = DefaultActionGroup(
            action("New Session…", AllIcons.General.Add) { dialogNew() },
            action("New Session in Directory…", AllIcons.Actions.MenuOpen) {
                FileChooser.chooseFile(FileChooserDescriptorFactory.createSingleFolderDescriptor(), project, null)
                    ?.let { dialogNew(it.path) }
            },
            Separator.getInstance(),
            action("New Folder", AllIcons.Actions.NewFolder) { newFolder(null) },
        )
        val showArchived = object : DumbAwareToggleAction("Show Archived", "Archived sessions appear in place, dimmed", ARCHIVE_ICON),
            RightAlignedToolbarAction {
            override fun isSelected(e: AnActionEvent) = store.state.showArchived
            override fun setSelected(e: AnActionEvent, state: Boolean) {
                store.state.showArchived = state
                rebuild()
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        }
        return DefaultActionGroup().apply {
            add(SplitNewAction({ quickNew(null) }, more))
            add(object : DumbAwareToggleAction("Search", "Filter the list by session and folder names (Ctrl+F)", AllIcons.Actions.Search) {
                override fun isSelected(e: AnActionEvent) = searchField.isVisible
                override fun setSelected(e: AnActionEvent, state: Boolean) = if (state) openSearch() else closeSearch()
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(showArchived)
            add(object : DumbAwareToggleAction("Open Sessions in Editor", "Off: sessions open as tabs in this tool window", AllIcons.Actions.SplitVertically),
                RightAlignedToolbarAction {
                override fun isSelected(e: AnActionEvent) = store.state.openInEditor
                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    store.state.openInEditor = state
                }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(object : DumbAwareToggleAction(
                "Run Sessions in Background",
                "On: sessions keep running in the background and tabs attach to them. " +
                    "Off: a tab runs claude itself (no attach); closing the tab ends the session",
                AllIcons.Nodes.Console,
            ), RightAlignedToolbarAction {
                override fun isSelected(e: AnActionEvent) = store.state.attach
                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    store.state.attach = state
                }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
        }
    }

    private fun contextMenu(): DefaultActionGroup = DefaultActionGroup(
        sessionAction("Open") { manager.open(it.id) }.hint(KeyEvent.VK_ENTER),
        sessionAction("Open in Editor") { manager.open(it.id, where = true) },
        sessionAction("Open in Tool Window") { manager.open(it.id, where = false) },
        sessionAction("Rename…") { manager.renameInteractive(it.id) }.hint(KeyEvent.VK_F2),
        sessionAction("Move to Folder…") { pickFolder(it) },
        object : DumbAwareAction() {
            override fun update(e: AnActionEvent) {
                val a = selectedSession()
                e.presentation.isEnabledAndVisible = a != null
                e.presentation.text = if (a != null && store.isArchived(a.sessionId)) "Unarchive" else "Archive"
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun actionPerformed(e: AnActionEvent) {
                selectedSession()?.let { toggleArchived(it) }
            }
        }.hint(KeyEvent.VK_DELETE, InputEvent.CTRL_DOWN_MASK),
        Separator.getInstance(),
        sessionAction("Stop", { it.live && it.kind != Status.STOPPED && it.kind != Status.STARTING }) { manager.stop(it.id) },
        sessionAction("Delete…", { it.background && it.kind != Status.STARTING }) { confirmDelete(it) }.hint(KeyEvent.VK_DELETE),
        object : DumbAwareAction("New Session Here") {
            private fun cwd() = (tree.lastSelectedPathComponent as? SectionNode)?.cwd
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = cwd() != null
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun actionPerformed(e: AnActionEvent) {
                cwd()?.let { quickNewIn(it) }
            }
        },
        folderAction("New Session Here") { quickNew(it.id) },
        folderAction("New Session Here…") { dialogNew() },
        folderAction("New Subfolder…") { newFolder(it.id) },
        folderAction("Rename Folder…") { renameFolder(it) }.hint(KeyEvent.VK_F2),
        Separator.getInstance(),
        folderAction("Delete Folder…") { confirmDeleteFolder(it) }.hint(KeyEvent.VK_DELETE),
    )

    private fun pickFolder(a: Agent) {
        val choices = listOf(FolderChoice(null, "(no folder)")) +
            store.state.folders.map { FolderChoice(it.id, store.folderPath(it.id)) }.sortedBy { it.toString() }
        JBPopupFactory.getInstance().createPopupChooserBuilder(choices)
            .setTitle("Move to Folder")
            .setRenderer(SimpleListCellRenderer.create("") { it.toString() })
            .setItemChosenCallback { manager.moveToFolder(a, it.id) }
            .createPopup().showInFocusCenter()
    }

    private fun action(text: String, icon: javax.swing.Icon?, block: () -> Unit): AnAction =
        object : DumbAwareAction(text, null, icon) {
            override fun actionPerformed(e: AnActionEvent) = block()
        }

    /** The shortcut shown next to a menu item; the key itself is handled by [keyAction]. */
    private fun AnAction.hint(key: Int, modifiers: Int = 0): AnAction =
        apply { shortcutSet = CustomShortcutSet(KeyStroke.getKeyStroke(key, modifiers)) }

    private fun sessionAction(text: String, block: (Agent) -> Unit): AnAction = sessionAction(text, { true }, block)

    private fun sessionAction(text: String, applies: (Agent) -> Boolean, block: (Agent) -> Unit): AnAction = object : DumbAwareAction(text) {
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabledAndVisible = selectedSession()?.let(applies) == true
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            selectedSession()?.let(block)
        }
    }

    private fun folderAction(text: String, block: (FolderEntry) -> Unit): AnAction = object : DumbAwareAction(text) {
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabledAndVisible = tree.lastSelectedPathComponent is FolderNode
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            (tree.lastSelectedPathComponent as? FolderNode)?.let { block(it.folder) }
        }
    }
}
