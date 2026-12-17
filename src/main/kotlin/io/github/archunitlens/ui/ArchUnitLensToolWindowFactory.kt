package io.github.archunitlens.ui

import com.intellij.ide.DefaultTreeExpander
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.module.Module
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.ModuleListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootEvent
import com.intellij.openapi.roots.ModuleRootListener
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.ui.SimpleToolWindowPanel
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
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.util.Function
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.isEnabledBy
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
import io.github.archunitlens.settings.archUnitLensSettingsFor
import java.awt.BorderLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyEvent
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.Timer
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
 *
 * The panel is a [SimpleToolWindowPanel] with the toolbar of [createRuleOverviewToolbar] above a search field, the
 * summary, and a splitter of the "rule file › rule" tree and the details. The splitter stacks the tree above the
 * details while the panel is taller than wide, as in a side tool window, and puts them side by side otherwise.
 *
 * "Find violations of this rule" searches the project for the warnings of the selected live rule in a background task
 * and shows the last search in the details of its rule, see [RuleViolationsView]. A source, root, settings, or module
 * change after the search started marks its result as possibly outdated.
 */
internal class ArchUnitLensRuleOverviewPanel(
    private val project: Project,
    private val readDiscoveries: (currentFile: CurrentJavaFile?) -> ArchRuleDiscoverySnapshot = { currentFile ->
        val service = project.service<ArchRuleProjectService>()
        if (currentFile == null) service.discoverySnapshot() else service.discoverySnapshot(currentFile.file, currentFile.packageName)
    },
    private val isOverviewVisible: (() -> Boolean)? = null,
) : SimpleToolWindowPanel(true, true),
    Disposable {
    private val searchField = SearchTextField(false).apply {
        textEditor.emptyText.text = ArchUnitLensBundle.message("toolwindow.search.placeholder")
        textEditor.accessibleContext.accessibleName = ArchUnitLensBundle.message("toolwindow.search.placeholder")
    }
    private val displayFilters = EnumMap<RuleOverviewDisplayFilter, Boolean>(RuleOverviewDisplayFilter::class.java)
    private var pendingRuleSelection: PendingRuleSelection? = null
    private val ruleTree = RuleOverviewTree()
    private val summaryPanel = JPanel().apply {
        name = RULE_OVERVIEW_SUMMARY_NAME
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.empty(0, SUMMARY_PADDING, SUMMARY_PADDING / 2, SUMMARY_PADDING)
        isVisible = false
    }
    private val violationsView = RuleViolationsView(this, ::navigate, runAgain = ::rerunViolationSearch, cancel = ::cancelViolationSearch)
    private val details = RuleOverviewDetailsPanel(::navigate, violationsView)
    private val splitter = OnePixelSplitter(true, SPLITTER_PROPORTION).apply {
        firstComponent = ScrollPaneFactory.createScrollPane(ruleTree.component, true)
        secondComponent = details
    }
    internal val openSourceAction = OpenRuleSourceAction(this)

    /** The last violation search, shown in the details of its rule; `null` before the first one. */
    private var violationSearch: RuleViolationSearchState? = null
    private var runningViolationSearch: RuleViolationSearchTask? = null

    /** Counts the settings and module structure changes, which can change the warnings of a rule without a PSI change. */
    private var violationInputChanges = 0L
    private val refreshCoalesceKey = Any()
    private val navigationCoalesceKey = Any()
    private val searchDebounceTimer = Timer(SEARCH_DEBOUNCE_MILLIS) { applyFilters() }.apply {
        isRepeats = false
    }
    private val sourceChangeDebounceTimer = Timer(SOURCE_CHANGE_DEBOUNCE_MILLIS) { refreshAfterSourceChange() }.apply {
        isRepeats = false
    }
    private var disposed = false
    private var persistingDisplayFilter = false
    private var sourceChangedWhileHidden = false
    private val sourceChangePosted = AtomicBoolean()

    @Volatile
    private var refreshGeneration = 0

    private var latestSnapshot: RuleOverviewSnapshot? = null
    private var latestOverviewText: String = ArchUnitLensBundle.message("toolwindow.loading")

    val preferredFocusComponent: JComponent = searchField.textEditor

    /** Lists only the rules that apply to the Java file of the selected editor; setting it reads the rules again. */
    internal var currentFileOnly = false
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    init {
        resetFiltersFromSettings()
        toolbar = createRuleOverviewToolbar(this, ruleTree.component, DefaultTreeExpander(ruleTree.component)).component
        setContent(
            JPanel(BorderLayout()).apply {
                add(
                    JPanel(BorderLayout()).apply {
                        add(
                            searchField.apply { border = JBUI.Borders.empty(SUMMARY_PADDING / 2, SUMMARY_PADDING / 2) },
                            BorderLayout.NORTH,
                        )
                        add(summaryPanel, BorderLayout.CENTER)
                    },
                    BorderLayout.NORTH,
                )
                add(splitter, BorderLayout.CENTER)
            },
        )
        addComponentListener(
            object : ComponentAdapter() {
                override fun componentResized(event: ComponentEvent) {
                    val stacked = width < height
                    if (splitter.orientation != stacked) splitter.orientation = stacked
                }
            },
        )

        // Jump to Source opens a rule or a rule file; Enter and double-click open a rule and expand or collapse a file.
        openSourceAction.registerCustomShortcutSet(CommonShortcuts.getEditSource(), ruleTree.component, this)
        installRowActivation(ruleTree.component, this, isGroupRow = { it is RuleOverviewFileRow }, open = ::openSelectedSource)
        searchField.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = scheduleSearch()
            override fun removeUpdate(event: DocumentEvent) = scheduleSearch()
            override fun changedUpdate(event: DocumentEvent) = scheduleSearch()
        })
        ruleTree.onSelectionChanged {
            details.showNotice(null)
            updateDetails()
        }
        addHierarchyListener { event ->
            if (event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) refreshIfShownWithChangedSources()
        }
        val connection = project.messageBus.connect(this)
        connection.subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    if (currentFileOnly) refresh()
                }
            },
        )
        connection.subscribe(
            ARCH_UNIT_LENS_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener {
                resetFiltersFromSettings()
                // A display filter persisted by this panel cannot change discoveries; its action re-filters instead.
                if (!persistingDisplayFilter) {
                    violationInputChanges++
                    refresh()
                }
            },
        )
        connection.subscribe(
            ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener {
                violationInputChanges++
                refresh()
            },
        )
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
        violationInputChanges++
        if (!disposed) scheduleRefreshAfterSourceChange()
    }

    override fun dispose() {
        disposed = true
        refreshGeneration++
        searchDebounceTimer.stop()
        sourceChangeDebounceTimer.stop()
        runningViolationSearch?.cancel()
        runningViolationSearch = null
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

    /** Reads the rules again off the EDT and shows them once read; a later call supersedes an earlier one. */
    internal fun refresh() {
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
            showSupported = isDisplayFilterSelected(RuleOverviewDisplayFilter.SUPPORTED),
            showUnsupported = isDisplayFilterSelected(RuleOverviewDisplayFilter.UNSUPPORTED),
            showUnconfirmed = isDisplayFilterSelected(RuleOverviewDisplayFilter.UNCONFIRMED),
            searchQuery = searchField.text,
            currentPackage = snapshot.currentPackage,
            currentPackageOnly = snapshot.currentFileOnly,
            showDiagnostics = isDisplayFilterSelected(RuleOverviewDisplayFilter.DIAGNOSTICS),
        )
        latestOverviewText = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = snapshot.discoveries,
            metrics = snapshot.metrics,
            filter = filter,
            emptyStateDiagnosis = snapshot.emptyStateDiagnosis,
        )
        val shown = ArchUnitLensRuleOverviewFormatter.filteredDiscoveries(snapshot.discoveries, filter)
        updateSummary(snapshot.summary, shown.size)
        ruleTree.show(ArchUnitLensRuleOverviewFormatter.groupByFile(shown))
        updateDetails()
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

    /** Shows the details and links of the selected rule or rule file, or the whole overview text without a selection. */
    private fun updateDetails() {
        val currentPackage = latestSnapshot?.currentPackage
        val rule = ruleTree.selectedRule
        val file = ruleTree.selectedFile
        when {
            rule != null -> details.show(ArchUnitLensRuleOverviewFormatter.renderDetails(rule.item, currentPackage), ruleLinks(rule.item))
            file != null -> details.show(ArchUnitLensRuleOverviewFormatter.renderFileDetails(file.group, currentPackage), fileLinks(file.group))
            else -> details.show(latestOverviewText, emptyList())
        }
        val search = violationSearch?.takeIf { rule != null && it.key == rule.selectionKey }
        if (search != null) {
            violationsView.show(search, outdated = search is RuleViolationSearchState.Finished && search.inputs != currentViolationInputs())
        }
        details.showSection(search != null)
    }

    /** Whether the selected rule is live, so "Find violations of this rule" can search for its warnings. */
    internal fun canFindViolationsOfSelectedRule(): Boolean = ruleTree.selectedRule?.item?.status() == RuleOverviewStatus.LIVE

    /**
     * Searches the project in the background for the warnings that the editor shows for the selected live rule, and shows
     * them in its details; a search that runs is canceled first.
     */
    internal fun findViolationsOfSelectedRule() {
        val row = ruleTree.selectedRule ?: return
        startViolationSearch(row.item)
    }

    private fun rerunViolationSearch() {
        val key = violationSearch?.key ?: return
        val item = latestSnapshot?.discoveries?.firstOrNull { it.selectionKey() == key }
        if (item?.status() != RuleOverviewStatus.LIVE) {
            details.showNotice(ArchUnitLensBundle.message("toolwindow.violations.ruleGone"))
            return
        }
        startViolationSearch(item)
    }

    private fun startViolationSearch(item: RuleOverviewItem) {
        if (disposed || project.isDisposed) return
        val rule = item.discovery.liveRule ?: return
        val key = item.selectionKey()
        runningViolationSearch?.cancel()
        runningViolationSearch = null
        details.showNotice(null)
        if (!rule.isEnabledBy(archUnitLensSettingsFor(project))) {
            violationSearch = RuleViolationSearchState.TurnedOff(key, item.shownName)
            updateDetails()
            return
        }
        val task = RuleViolationSearchTask(key, item.shownName, currentViolationInputs())
        runningViolationSearch = task
        violationSearch = RuleViolationSearchState.Running(key, item.shownName)
        updateDetails()
        task.queue()
    }

    private fun cancelViolationSearch() {
        runningViolationSearch?.cancel()
    }

    private fun finishViolationSearch(
        task: RuleViolationSearchTask,
        state: RuleViolationSearchState,
    ) {
        if (disposed || runningViolationSearch !== task) return
        runningViolationSearch = null
        violationSearch = state
        updateDetails()
    }

    private fun currentViolationInputs(): RuleViolationSearchInputs = RuleViolationSearchInputs(
        psiModificationCount = PsiModificationTracker.getInstance(project).modificationCount,
        rootModificationCount = ProjectRootModificationTracker.getInstance(project).modificationCount,
        overviewInputChanges = violationInputChanges,
    )

    /**
     * Searches for the warnings of the rule of [key] with [searchRuleViolations] off the EDT, with the progress in the
     * status bar, where it can be canceled, and reports the outcome to this panel on the EDT. Disposing the panel cancels
     * it, and the read actions of the search expire with the panel.
     */
    private inner class RuleViolationSearchTask(
        private val key: RuleOverviewSelectionKey,
        private val ruleName: String,
        private val inputs: RuleViolationSearchInputs,
    ) : Task.Backgroundable(project, ArchUnitLensBundle.message("toolwindow.violations.progress.title", ruleName), true) {
        @Volatile
        private var indicator: ProgressIndicator? = null

        @Volatile
        private var cancelRequested = false

        @Volatile
        private var result: RuleViolationSearchResult? = null

        override fun run(indicator: ProgressIndicator) {
            this.indicator = indicator
            if (cancelRequested) indicator.cancel()
            result = searchRuleViolations(project, key, indicator, this@ArchUnitLensRuleOverviewPanel)
        }

        fun cancel() {
            cancelRequested = true
            indicator?.cancel()
        }

        override fun onSuccess() {
            val found = result ?: return finishViolationSearch(this, RuleViolationSearchState.Failed(key, ruleName))
            finishViolationSearch(this, RuleViolationSearchState.Finished(key, ruleName, found, inputs))
        }

        override fun onCancel() = finishViolationSearch(this, RuleViolationSearchState.Cancelled(key, ruleName))

        override fun onThrowable(error: Throwable) {
            LOG.warn("ArchUnit Lens could not search for the violations of $ruleName", error)
            finishViolationSearch(this, RuleViolationSearchState.Failed(key, ruleName))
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
        currentFileOnly = currentFileOnly,
        selectedFile = FileEditorManager.getInstance(project).selectedFiles.firstOrNull(),
    )

    private fun resetFiltersFromSettings() {
        val state = service<ArchUnitLensSettings>().state
        RuleOverviewDisplayFilter.entries.forEach { displayFilters[it] = it.read(state) }
    }

    /** The value of [filter] as this panel shows it: the setting as it was last published. */
    internal fun isDisplayFilterSelected(filter: RuleOverviewDisplayFilter): Boolean = displayFilters[filter] ?: true

    /** Stores [selected] as the setting of [filter] alone, leaving the other filters as stored, and re-filters the rules. */
    internal fun setDisplayFilterSelected(
        filter: RuleOverviewDisplayFilter,
        selected: Boolean,
    ) {
        displayFilters[filter] = selected
        persistingDisplayFilter = true
        try {
            service<ArchUnitLensSettings>().update { state -> filter.write(state, selected) }
        } finally {
            persistingDisplayFilter = false
        }
        applyFilters()
    }

    internal fun hasSelectedSource(): Boolean = ruleTree.selectedRule != null || ruleTree.selectedFile?.group?.fileUrl != null

    /** Opens the declaration of the selected rule, or the selected rule file. */
    internal fun openSelectedSource() {
        val rule = ruleTree.selectedRule
        val fileUrl = ruleTree.selectedFile?.group?.fileUrl
        when {
            rule != null -> navigate(RuleOverviewNavigationTarget.RuleSource(rule.item.discovery.descriptor.sourcePointer))
            fileUrl != null -> navigate(RuleOverviewNavigationTarget.RuleFile(fileUrl))
        }
    }

    /**
     * Opens [target] once a read action off the EDT has found it, or says in the details why it opens nothing. A target
     * that no longer exists means the overview lists rules that a source change removed, so it reads the rules again;
     * a warning that no longer exists means the search result is outdated, which only a new search corrects.
     */
    private fun navigate(target: RuleOverviewNavigationTarget) {
        if (disposed || project.isDisposed) return
        ReadAction.nonBlocking<RuleOverviewNavigation> { target.resolve(project) }
            .inSmartMode(project)
            .expireWith(this)
            .coalesceBy(navigationCoalesceKey)
            .finishOnUiThread(ModalityState.defaultModalityState()) { navigation -> showNavigation(target, navigation) }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    private fun showNavigation(
        target: RuleOverviewNavigationTarget,
        navigation: RuleOverviewNavigation,
    ) {
        when {
            navigation is RuleOverviewNavigation.Open && navigation.navigatable.canNavigate() -> {
                details.showNotice(null)
                navigation.navigatable.navigate(true)
            }
            navigation is RuleOverviewNavigation.Gone && target is RuleOverviewNavigationTarget.Violation ->
                details.showNotice(ArchUnitLensBundle.message("toolwindow.navigation.violationGone"))
            navigation is RuleOverviewNavigation.Gone -> {
                details.showNotice(ArchUnitLensBundle.message("toolwindow.navigation.gone"))
                refresh()
            }
            else -> details.showNotice(ArchUnitLensBundle.message("toolwindow.navigation.cannotOpen"))
        }
    }

    internal fun copyOverviewDiagnostics() {
        CopyPasteManager.getInstance().setContents(StringSelection(latestOverviewText))
    }

    /**
     * Selects the rule identified by [key]. When the tree does not show it, the overview refreshes and, once that
     * refresh completes, selects the rule or says in the details that the current filters do not list it.
     */
    internal fun selectRule(key: RuleOverviewSelectionKey) {
        if (disposed) return
        if (ruleTree.selectRule(key)) {
            pendingRuleSelection = null
            return
        }
        refresh()
        pendingRuleSelection = PendingRuleSelection(key, refreshGeneration)
    }

    private fun applyPendingRuleSelection(completedGeneration: Int) {
        val pending = pendingRuleSelection?.takeIf { completedGeneration >= it.generation } ?: return
        pendingRuleSelection = null
        if (ruleTree.selectRule(pending.key)) return
        ruleTree.clearSelection()
        val name = latestSnapshot?.discoveries?.firstOrNull { it.selectionKey() == pending.key }?.shownName ?: pending.key.id.label
        details.show(ArchUnitLensBundle.message("toolwindow.selectRule.notListed", name) + "\n\n" + latestOverviewText, emptyList())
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

private val LOG = logger<ArchUnitLensRuleOverviewPanel>()

private const val ARCH_RULE_FQN = "com.tngtech.archunit.lang.ArchRule"
private const val SPLITTER_PROPORTION = 0.4f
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
