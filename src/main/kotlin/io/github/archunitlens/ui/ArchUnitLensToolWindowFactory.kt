package io.github.archunitlens.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.ModuleListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootEvent
import com.intellij.openapi.roots.ModuleRootListener
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiTreeAnyChangeAbstractAdapter
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.Function
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleDiscoverySnapshot
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.declaringModuleName
import io.github.archunitlens.settings.ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED
import io.github.archunitlens.settings.ARCH_UNIT_LENS_SETTINGS_CHANGED
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.ArchUnitLensSettingsListener
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.HierarchyEvent
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JSplitPane
import javax.swing.ListSelectionModel
import javax.swing.Timer
import javax.swing.ToolTipManager
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/**
 * Creates the ArchUnit Lens rule overview tool window.
 *
 * The factory is intentionally a class because IntelliJ Platform owns extension
 * instantiation for `plugin.xml` registrations.
 */
// Compatibility bridges would invoke internal platform defaults instead of inheriting them.
@JvmDefaultWithoutCompatibility
class ArchUnitLensToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(
        project: Project,
        toolWindow: ToolWindow,
    ) {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        val content = toolWindow.contentManager.factory.createContent(
            panel,
            ArchUnitLensBundle.message("toolwindow.content.rules"),
            false,
        )
        content.setDisposer(panel)
        content.preferredFocusableComponent = panel.preferredFocusComponent
        toolWindow.contentManager.addContent(content)
    }
}

/**
 * Keeps one overview synchronized with preferences, rule sources, and the selected editor for its content lifetime.
 *
 * Discoveries are read again only for Refresh, settings changes not made by this panel's display filters,
 * current-file changes, and Java PSI changes while the overview is showing. Search and display filter changes
 * re-filter the last read snapshot in memory.
 */
internal class ArchUnitLensRuleOverviewPanel(
    private val project: Project,
    private val readDiscoveries: (currentFile: CurrentJavaFile?) -> ArchRuleDiscoverySnapshot = { currentFile ->
        val service = project.service<ArchRuleProjectService>()
        if (currentFile == null) service.discoverySnapshot() else service.discoverySnapshot(currentFile.file, currentFile.packageName)
    },
    private val isOverviewVisible: (() -> Boolean)? = null,
) : JPanel(BorderLayout()),
    Disposable {
    private val searchField = JBTextField(SEARCH_FIELD_COLUMNS).apply {
        emptyText.text = ArchUnitLensBundle.message("toolwindow.search.placeholder")
    }
    private val showSupported = JCheckBox(ArchUnitLensBundle.message("toolwindow.filter.supported"))
    private val showUnsupported = JCheckBox(ArchUnitLensBundle.message("toolwindow.filter.unsupported"))
    private val showUnconfirmed = JCheckBox(ArchUnitLensBundle.message("toolwindow.filter.unconfirmed"))
    private val currentFileOnly = JCheckBox(ArchUnitLensBundle.message("toolwindow.filter.currentFile"))
    private val showDiagnostics = JCheckBox(ArchUnitLensBundle.message("toolwindow.filter.diagnostics"))
    private val refreshButton = JButton(ArchUnitLensBundle.message("toolwindow.refresh"))
    private val openSourceButton = JButton(ArchUnitLensBundle.message("toolwindow.openSource"))
    private val copyDiagnosticsButton = JButton(ArchUnitLensBundle.message("toolwindow.copyDiagnostics"))
    private val listModel = DefaultListModel<RuleOverviewRow>()
    private var pendingRuleSelection: PendingRuleSelection? = null
    private val ruleList = JBList(listModel).apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        cellRenderer = RuleOverviewRowRenderer()
        // The renderer's tooltip gives the whole status when the row clips its reason.
        ToolTipManager.sharedInstance().registerComponent(this)
    }
    private val summaryPanel = JPanel().apply {
        name = RULE_OVERVIEW_SUMMARY_NAME
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.empty(0, SUMMARY_PADDING, SUMMARY_PADDING / 2, SUMMARY_PADDING)
        isVisible = false
    }
    private val details = JBTextArea().apply {
        isEditable = false
        lineWrap = false
        text = ArchUnitLensBundle.message("toolwindow.loading")
    }
    private val refreshCoalesceKey = Any()
    private val searchDebounceTimer = Timer(SEARCH_DEBOUNCE_MILLIS) { applyFilters() }.apply {
        isRepeats = false
    }
    private val sourceChangeDebounceTimer = Timer(SOURCE_CHANGE_DEBOUNCE_MILLIS) { refreshAfterSourceChange() }.apply {
        isRepeats = false
    }
    private var disposed = false
    private var rebuildingList = false
    private var persistingDisplayFilter = false
    private var sourceChangedWhileHidden = false
    private val sourceChangePosted = AtomicBoolean()

    @Volatile
    private var refreshGeneration = 0

    private var latestSnapshot: RuleOverviewSnapshot? = null
    private var latestOverviewText: String = ArchUnitLensBundle.message("toolwindow.loading")

    val preferredFocusComponent = searchField

    init {
        resetFiltersFromSettings()
        add(
            JPanel(BorderLayout()).apply {
                add(toolbar(), BorderLayout.NORTH)
                add(summaryPanel, BorderLayout.CENTER)
            },
            BorderLayout.NORTH,
        )
        add(
            JSplitPane(JSplitPane.HORIZONTAL_SPLIT, JBScrollPane(ruleList), JBScrollPane(details)).apply {
                resizeWeight = 0.35
            },
            BorderLayout.CENTER,
        )

        refreshButton.addActionListener { refresh() }
        openSourceButton.addActionListener { openSelectedRuleSource() }
        copyDiagnosticsButton.addActionListener { copyOverviewDiagnostics() }
        listOf(showSupported, showUnsupported, showUnconfirmed, showDiagnostics).forEach { checkbox ->
            checkbox.addActionListener {
                persistingDisplayFilter = true
                try {
                    persistOverviewSetting(checkbox)
                } finally {
                    persistingDisplayFilter = false
                }
                applyFilters()
            }
        }
        currentFileOnly.addActionListener { refresh() }
        searchField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = scheduleSearch()
            override fun removeUpdate(event: DocumentEvent) = scheduleSearch()
            override fun changedUpdate(event: DocumentEvent) = scheduleSearch()
        })
        ruleList.addListSelectionListener {
            if (!rebuildingList) updateDetails()
        }
        addHierarchyListener { event ->
            if (event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) refreshIfShownWithChangedSources()
        }
        val connection = project.messageBus.connect(this)
        connection.subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    if (currentFileOnly.isSelected) refresh()
                }
            },
        )
        connection.subscribe(
            ARCH_UNIT_LENS_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener {
                resetFiltersFromSettings()
                // A display filter persisted by this panel cannot change discoveries; its action re-filters instead.
                if (!persistingDisplayFilter) refresh()
            },
        )
        connection.subscribe(ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED, ArchUnitLensSettingsListener { refresh() })
        // Which rules apply to a file depends on the module roots and dependencies, which change without a PSI change.
        connection.subscribe(
            ModuleRootListener.TOPIC,
            object : ModuleRootListener {
                override fun rootsChanged(event: ModuleRootEvent) {
                    if (!disposed) scheduleRefreshAfterSourceChange()
                }
            },
        )
        // The module name of an execution path decides which files a rule applies to, and a rename, an addition, or a
        // removal of a module is not always reported as a roots change.
        connection.subscribe(
            ModuleListener.TOPIC,
            object : ModuleListener {
                override fun modulesAdded(
                    project: Project,
                    modules: List<Module>,
                ) = refreshAfterModuleStructureChange()

                override fun moduleRemoved(
                    project: Project,
                    module: Module,
                ) = refreshAfterModuleStructureChange()

                override fun modulesRenamed(
                    project: Project,
                    modules: List<Module>,
                    oldNameProvider: Function<in Module, String>,
                ) = refreshAfterModuleStructureChange()
            },
        )
        PsiManager.getInstance(project).addPsiTreeChangeListener(
            object : PsiTreeAnyChangeAbstractAdapter() {
                override fun onChange(file: PsiFile?) {
                    if (file != null && file !is PsiJavaFile) return
                    val application = ApplicationManager.getApplication()
                    if (application.isDispatchThread) {
                        scheduleRefreshAfterSourceChange()
                    } else if (sourceChangePosted.compareAndSet(false, true)) {
                        application.invokeLater({
                            sourceChangePosted.set(false)
                            if (!disposed) scheduleRefreshAfterSourceChange()
                        }, ModalityState.any())
                    }
                }
            },
            this,
        )
        refresh()
    }

    private fun refreshAfterModuleStructureChange() {
        if (!disposed) scheduleRefreshAfterSourceChange()
    }

    override fun dispose() {
        disposed = true
        refreshGeneration++
        searchDebounceTimer.stop()
        sourceChangeDebounceTimer.stop()
    }

    private fun toolbar(): JPanel = JPanel(FlowLayout(FlowLayout.LEFT)).apply {
        add(refreshButton)
        add(JLabel(ArchUnitLensBundle.message("toolwindow.search.label")))
        add(searchField)
        add(showSupported)
        add(showUnsupported)
        add(showUnconfirmed)
        add(currentFileOnly)
        add(showDiagnostics)
        add(openSourceButton)
        add(copyDiagnosticsButton)
    }

    private fun overviewVisible(): Boolean = isOverviewVisible?.invoke() ?: isShowing

    private fun scheduleSearch() {
        if (!disposed) searchDebounceTimer.restart()
    }

    // The PSI listener is removed with this panel, so no disposed check is needed here.
    private fun scheduleRefreshAfterSourceChange() {
        if (project.isDisposed) return
        if (overviewVisible()) {
            sourceChangeDebounceTimer.restart()
        } else {
            sourceChangedWhileHidden = true
        }
    }

    private fun refreshAfterSourceChange() {
        if (overviewVisible()) {
            refresh()
        } else {
            sourceChangedWhileHidden = true
        }
    }

    private fun refreshIfShownWithChangedSources() {
        if (sourceChangedWhileHidden && overviewVisible()) refresh()
    }

    private fun refresh() {
        if (disposed || project.isDisposed) return
        refreshGeneration++
        sourceChangedWhileHidden = false
        sourceChangeDebounceTimer.stop()
        runRefresh(refreshGeneration)
    }

    private fun runRefresh(generation: Int) {
        val request = currentRefreshRequest()
        ReadAction.nonBlocking<RuleOverviewSnapshot> {
            readRuleOverviewSnapshot(request)
        }
            .inSmartMode(project)
            .expireWith(this)
            .expireWhen { project.isDisposed || generation != refreshGeneration }
            .coalesceBy(refreshCoalesceKey)
            .finishOnUiThread(ModalityState.defaultModalityState()) { snapshot ->
                if (!disposed && generation == refreshGeneration) {
                    latestSnapshot = snapshot
                    applyFilters()
                    applyPendingRuleSelection(generation)
                }
            }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    private fun applyFilters() {
        searchDebounceTimer.stop()
        val snapshot = latestSnapshot
        if (disposed || snapshot == null) return
        val filter = RuleOverviewFilter(
            showSupported = showSupported.isSelected,
            showUnsupported = showUnsupported.isSelected,
            showUnconfirmed = showUnconfirmed.isSelected,
            searchQuery = searchField.text,
            currentPackage = snapshot.currentPackage,
            currentPackageOnly = snapshot.currentFileOnly,
            showDiagnostics = showDiagnostics.isSelected,
        )
        latestOverviewText = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = snapshot.discoveries,
            metrics = snapshot.metrics,
            filter = filter,
            emptyStateDiagnosis = snapshot.emptyStateDiagnosis,
        )
        val shown = ArchUnitLensRuleOverviewFormatter.filteredDiscoveries(snapshot.discoveries, filter)
        updateSummary(snapshot.summary, shown.size)
        rebuildList(shown.map(::RuleOverviewRow))
    }

    /** Counts every rule of the snapshot, so the header does not change with the search and the display filters. */
    private fun updateSummary(
        summary: RuleOverviewSummary,
        shownRules: Int,
    ) {
        summaryPanel.removeAll()
        summaryPanel.isVisible = summary.total > 0
        if (summary.total > 0) {
            val countsKey = if (shownRules == summary.total) "toolwindow.summary.counts" else "toolwindow.summary.counts.filtered"
            summaryPanel.add(
                JBLabel(
                    ArchUnitLensBundle.message(countsKey, summary.total, summary.live, summary.metadataOnly, summary.unconfirmed, shownRules),
                ).apply {
                    name = RULE_OVERVIEW_SUMMARY_COUNTS_NAME
                    toolTipText = summary.reasons.takeIf { it.size > MAX_SUMMARY_REASONS }?.let(::reasonsTooltip)
                },
            )
            summary.reasons.take(MAX_SUMMARY_REASONS).forEach { summaryPanel.add(reasonLabel(reasonText(it))) }
            val hidden = summary.reasons.size - MAX_SUMMARY_REASONS
            if (hidden > 0) summaryPanel.add(reasonLabel(ArchUnitLensBundle.message("toolwindow.summary.reasons.more", hidden)))
        }
        summaryPanel.revalidate()
        summaryPanel.repaint()
    }

    private fun reasonLabel(text: String): JBLabel = JBLabel(text).apply {
        name = RULE_OVERVIEW_SUMMARY_REASON_NAME
        foreground = UIUtil.getContextHelpForeground()
        border = JBUI.Borders.emptyLeft(SUMMARY_PADDING)
    }

    private fun reasonText(reason: RuleOverviewReasonCount): String = ArchUnitLensBundle.message("toolwindow.summary.reason", reason.reason, reason.count)

    private fun reasonsTooltip(reasons: List<RuleOverviewReasonCount>): String = reasons.joinToString(separator = "<br>", prefix = "<html>", postfix = "</html>") {
        StringUtil.escapeXmlEntities(reasonText(it))
    }

    private fun rebuildList(rows: List<RuleOverviewRow>) {
        if (rows.map { it.selectionKey } == listModel.elements().toList().map { it.selectionKey }) {
            // Same rules in the same order: swap in the new content without touching selection or scroll position.
            rows.forEachIndexed { index, row -> listModel.set(index, row) }
            updateDetails()
            return
        }
        val selectedKey = ruleList.selectedValue?.selectionKey
        rebuildingList = true
        try {
            listModel.clear()
            listModel.addAll(rows)
            val retainedIndex = rows.indexOfFirst { it.selectionKey == selectedKey }
            when {
                rows.isEmpty() -> ruleList.clearSelection()
                selectedKey != null && retainedIndex >= 0 -> ruleList.selectedIndex = retainedIndex
                else -> ruleList.selectedIndex = 0
            }
        } finally {
            rebuildingList = false
        }
        if (ruleList.selectedIndex >= 0) ruleList.ensureIndexIsVisible(ruleList.selectedIndex)
        updateDetails()
    }

    private fun updateDetails() {
        val row = ruleList.selectedValue
        openSourceButton.isEnabled = row != null
        val text = row?.let {
            ArchUnitLensRuleOverviewFormatter.renderDetails(it.item, latestSnapshot?.currentPackage)
        } ?: latestOverviewText
        if (details.text != text) {
            details.text = text
            details.caretPosition = 0
        }
    }

    private fun readRuleOverviewSnapshot(request: RuleOverviewRefreshRequest): RuleOverviewSnapshot {
        val currentFile = currentJavaFile(project, request.selectedFile)
        val discoverySnapshot = readDiscoveries(currentFile?.takeIf { request.currentFileOnly })
        return RuleOverviewSnapshot(
            currentPackage = currentFile?.packageName,
            currentFileOnly = request.currentFileOnly,
            discoveries = project.hasSeveralModules().let { several ->
                discoverySnapshot.discoveries.map { it.toOverviewItem(several) }.withShownNames()
            },
            metrics = discoverySnapshot.scanMetrics,
            emptyStateDiagnosis = diagnoseEmptyState(discoverySnapshot.scanMetrics),
        )
    }

    private fun diagnoseEmptyState(metrics: ArchRuleScanMetrics): RuleOverviewEmptyStateDiagnosis = if (metrics.supportedRules + metrics.unsupportedRules == 0) {
        RuleOverviewEmptyStateDiagnosis(archUnitOnClasspath = isArchUnitOnClasspath(project))
    } else {
        RuleOverviewEmptyStateDiagnosis()
    }

    private fun currentRefreshRequest(): RuleOverviewRefreshRequest = RuleOverviewRefreshRequest(
        currentFileOnly = currentFileOnly.isSelected,
        selectedFile = FileEditorManager.getInstance(project).selectedFiles.firstOrNull(),
    )

    private fun resetFiltersFromSettings() {
        val state = service<ArchUnitLensSettings>().state
        showSupported.isSelected = state.showSupportedRulesInOverview
        showUnsupported.isSelected = state.showUnsupportedRulesInOverview
        showUnconfirmed.isSelected = state.showUnconfirmedRulesInOverview
        showDiagnostics.isSelected = state.showDiagnosticsInOverview
    }

    private fun persistOverviewSetting(checkbox: JCheckBox) {
        service<ArchUnitLensSettings>().update { state ->
            when (checkbox) {
                showSupported -> state.showSupportedRulesInOverview = checkbox.isSelected
                showUnsupported -> state.showUnsupportedRulesInOverview = checkbox.isSelected
                showUnconfirmed -> state.showUnconfirmedRulesInOverview = checkbox.isSelected
                showDiagnostics -> state.showDiagnosticsInOverview = checkbox.isSelected
            }
        }
    }

    private fun openSelectedRuleSource() {
        val descriptor = readAction {
            val element = ruleList.selectedValue?.item?.discovery?.descriptor?.sourcePointer?.element ?: return@readAction null
            val virtualFile = element.containingFile?.virtualFile ?: return@readAction null
            OpenFileDescriptor(project, virtualFile, element.textOffset)
        } ?: return
        descriptor.navigate(true)
    }

    private fun copyOverviewDiagnostics() {
        CopyPasteManager.getInstance().setContents(StringSelection(latestOverviewText))
    }

    /**
     * Selects the rule identified by [key]. When the list does not show it, the overview refreshes and, once that
     * refresh completes, selects the rule or says in the details that the current filters do not list it.
     */
    internal fun selectRule(key: RuleOverviewSelectionKey) {
        if (disposed) return
        if (selectListedRule(key)) {
            pendingRuleSelection = null
            return
        }
        refresh()
        pendingRuleSelection = PendingRuleSelection(key, refreshGeneration)
    }

    private fun applyPendingRuleSelection(completedGeneration: Int) {
        val pending = pendingRuleSelection?.takeIf { completedGeneration >= it.generation } ?: return
        pendingRuleSelection = null
        if (selectListedRule(pending.key)) return
        ruleList.clearSelection()
        val name = latestSnapshot?.discoveries?.firstOrNull { it.selectionKey() == pending.key }?.shownName ?: pending.key.id.label
        details.text = ArchUnitLensBundle.message("toolwindow.selectRule.notListed", name) +
            "\n\n" + latestOverviewText
        details.caretPosition = 0
    }

    private fun selectListedRule(key: RuleOverviewSelectionKey): Boolean {
        val index = (0 until listModel.size()).indexOfFirst { listModel.getElementAt(it).selectionKey == key }
        if (index < 0) return false
        ruleList.selectedIndex = index
        ruleList.ensureIndexIsVisible(index)
        return true
    }
}

/** The Java file selected in the editor, whose rules the "current file only" filter lists. */
internal class CurrentJavaFile(
    val file: VirtualFile,
    val packageName: String,
)

private fun currentJavaFile(
    project: Project,
    selectedFile: VirtualFile?,
): CurrentJavaFile? {
    if (project.isDisposed || selectedFile?.isValid != true) {
        return null
    }
    val psiFile = selectedFile.let { PsiManager.getInstance(project).findFile(it) } as? PsiJavaFile ?: return null
    return CurrentJavaFile(selectedFile, psiFile.packageName)
}

/** Checks the whole project scope, including libraries. */
@RequiresReadLock
internal fun isArchUnitOnClasspath(project: Project): Boolean = JavaPsiFacade.getInstance(project)
    .findClass(ARCH_RULE_FQN, GlobalSearchScope.allScope(project)) != null

private fun <T> readAction(action: () -> T): T = ApplicationManager.getApplication().runReadAction<T>(action)

private const val ARCH_RULE_FQN = "com.tngtech.archunit.lang.ArchRule"
private const val SEARCH_FIELD_COLUMNS = 24
private const val SEARCH_DEBOUNCE_MILLIS = 250
private const val SOURCE_CHANGE_DEBOUNCE_MILLIS = 500
private const val SUMMARY_PADDING = 8
private const val MAX_SUMMARY_REASONS = 5
internal const val RULE_OVERVIEW_SUMMARY_NAME = "ruleOverviewSummary"
internal const val RULE_OVERVIEW_SUMMARY_COUNTS_NAME = "ruleOverviewSummaryCounts"
internal const val RULE_OVERVIEW_SUMMARY_REASON_NAME = "ruleOverviewSummaryReason"

private data class RuleOverviewRefreshRequest(
    val currentFileOnly: Boolean,
    val selectedFile: VirtualFile?,
)

private class RuleOverviewSnapshot(
    val currentPackage: String?,
    val currentFileOnly: Boolean,
    val discoveries: List<RuleOverviewItem>,
    val metrics: ArchRuleScanMetrics,
    val emptyStateDiagnosis: RuleOverviewEmptyStateDiagnosis,
) {
    val summary: RuleOverviewSummary = ArchUnitLensRuleOverviewFormatter.summarize(discoveries)
}

private class RuleOverviewRow(
    val item: RuleOverviewItem,
) {
    val selectionKey: RuleOverviewSelectionKey = item.selectionKey()

    override fun toString(): String = item.shownName
}

/**
 * Draws a row as the state icon of the rule, its shown name, and the reason it is not evaluated in the gray of
 * secondary text. The tooltip gives the whole status, which the row clips in a narrow tool window.
 */
private class RuleOverviewRowRenderer : ColoredListCellRenderer<RuleOverviewRow>() {
    override fun customizeCellRenderer(
        list: JList<out RuleOverviewRow>,
        value: RuleOverviewRow?,
        index: Int,
        selected: Boolean,
        hasFocus: Boolean,
    ) {
        val item = value?.item ?: return
        icon = if (item.status() == RuleOverviewStatus.LIVE) LIVE_RULE_ICON else METADATA_ONLY_RULE_ICON
        append(item.shownName)
        item.statusReason()?.let { append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
        toolTipText = ArchUnitLensBundle.message("overview.status", item.discovery.statusLabel())
    }
}

/**
 * Identifies the selected rule across overview rebuilds: the file that declares it and its [RuleId]. The file is part
 * of the key because two modules can each declare a class of the same binary name with a rule of the same name.
 */
internal data class RuleOverviewSelectionKey(
    val sourceFileUrl: String?,
    val id: RuleId,
)

/** A gutter request to select [key] once the refresh numbered [generation] or a later one completes. */
private class PendingRuleSelection(
    val key: RuleOverviewSelectionKey,
    val generation: Int,
)

private fun RuleOverviewItem.selectionKey(): RuleOverviewSelectionKey = RuleOverviewSelectionKey(
    sourceFileUrl = sourceFileUrl,
    id = discovery.id,
)

private fun DiscoveredArchRule.toOverviewItem(showPathModules: Boolean): RuleOverviewItem {
    val sourceFile = descriptor.sourcePointer.virtualFile
    return RuleOverviewItem(
        this,
        sourceFileName = sourceFile?.name,
        sourceFileUrl = sourceFile?.url,
        showPathModules = showPathModules,
        declaringModule = descriptor.sourcePointer.declaringModuleName(),
    )
}
