package io.github.archunitlens.settings

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.project.ProjectManager
import com.intellij.ui.EditorNotifications
import com.intellij.util.messages.Topic

/**
 * Persistent user preferences for ArchUnit Lens inspections and rule overview. A project can replace the rule family
 * values and the scan exclusions with its own ([ArchUnitLensProjectSettings]); read the values that hold for a project
 * with [archUnitLensSettingsFor].
 */
@Service(Service.Level.APP)
@State(
    name = "ArchUnitLensSettings",
    storages = [Storage(value = "archUnitLens.xml", roamingType = RoamingType.DISABLED)],
)
class ArchUnitLensSettings : PersistentStateComponent<ArchUnitLensSettingsState> {
    @Volatile
    private var currentState = ArchUnitLensSettingsState()

    override fun getState(): ArchUnitLensSettingsState = currentState

    @Volatile
    private var initialized = false

    /** State last compared for a refresh; read and written on the EDT after initialization. */
    @Volatile
    private var lastPublished = currentState.copy()

    override fun initializeComponent() {
        lastPublished = currentState.copy()
        initialized = true
    }

    /**
     * Installs [state] loaded from storage, trimming the exclusion value and replacing a stored legacy exclusion
     * default with the current default.
     *
     * The platform does not store values equal to the default, so users who kept the legacy default have no stored
     * exclusion value and receive the current default without this step. Customized values are kept unchanged and are
     * read as directory names by scan exclusion matching.
     *
     * After initialization, a loaded state that differs from the last published one in an inspection, discovery,
     * rule-file status, or overview value takes the same refresh path as [update]; the platform may call this off the
     * EDT, so the refresh runs on the EDT. The load during service creation does not refresh because no consumer can
     * have read the defaults before [initializeComponent] returns.
     */
    override fun loadState(state: ArchUnitLensSettingsState) {
        state.excludedPathFragments = state.excludedPathFragments.trim()
        if (state.excludedPathFragments == LEGACY_DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
            state.excludedPathFragments = DEFAULT_EXCLUDED_PATH_FRAGMENTS
        }
        currentState = state
        if (!initialized) return
        val application = ApplicationManager.getApplication()
        if (application.isDispatchThread) {
            publishPendingChange()
        } else {
            application.invokeLater({ publishPendingChange() }, ModalityState.any(), application.disposed)
        }
    }

    internal fun update(change: (ArchUnitLensSettingsState) -> Unit) {
        ApplicationManager.getApplication().assertIsDispatchThread()
        currentState = currentState.copy().also(change)
        publishPendingChange()
    }

    private fun publishPendingChange() {
        val previous = lastPublished
        val updated = currentState
        lastPublished = updated.copy()
        publishChange(previous, updated)
    }

    private fun publishChange(previous: ArchUnitLensSettingsState, updated: ArchUnitLensSettingsState) {
        val inspectionsChanged = previous.inspectionPreferences() != updated.inspectionPreferences()
        val discoveryChanged = previous.excludedPathFragments != updated.excludedPathFragments
        val ruleFileStatusChanged = previous.showRuleStatusInRuleFiles != updated.showRuleStatusInRuleFiles
        val overviewChanged = previous.overviewPreferences() != updated.overviewPreferences()
        val bannerChanged = previous.showEvaluationStatusBanner != updated.showEvaluationStatusBanner
        if (inspectionsChanged || discoveryChanged || ruleFileStatusChanged) {
            ProjectManager.getInstance().openProjects.filterNot { it.isDisposed }
                .filter { project ->
                    val followsApplicationValues =
                        project.serviceIfCreated<ArchUnitLensProjectSettings>()?.applicationRuleValuesChanged(updated.ruleValues()) ?: true
                    ruleFileStatusChanged || followsApplicationValues
                }
                .forEach { DaemonCodeAnalyzer.getInstance(it).restart("ArchUnit Lens settings changed") }
        }
        if (inspectionsChanged || discoveryChanged || overviewChanged) {
            ApplicationManager.getApplication().messageBus.syncPublisher(ARCH_UNIT_LENS_SETTINGS_CHANGED).settingsChanged()
        }
        // The banner reads the settings itself; the inspection passes that a restart runs update it for the other values.
        if (bannerChanged) {
            ProjectManager.getInstance().openProjects.filterNot { it.isDisposed }
                .forEach { EditorNotifications.getInstance(it).updateAllNotifications() }
        }
    }
}

/**
 * XML-serializable settings state. Defaults preserve the pre-settings behavior.
 */
class ArchUnitLensSettingsState {
    var classNamingRulesEnabled: Boolean = true
    var dependencyRulesEnabled: Boolean = true
    var annotationRulesEnabled: Boolean = true
    var interfaceRulesEnabled: Boolean = true
    var memberDeclarationRulesEnabled: Boolean = true
    var showSupportedRulesInOverview: Boolean = true
    var showUnsupportedRulesInOverview: Boolean = true
    var showUnconfirmedRulesInOverview: Boolean = true
    var showDiagnosticsInOverview: Boolean = true
    var excludedPathFragments: String = DEFAULT_EXCLUDED_PATH_FRAGMENTS
    var showRuleStatusInRuleFiles: Boolean = true

    /** Shows the evaluation status banner of #182 at the top of a Java file when rules that apply to it are not evaluated. */
    var showEvaluationStatusBanner: Boolean = true
}

internal const val DEFAULT_EXCLUDED_PATH_FRAGMENTS = "generated"

/** Default through 0.3.3; `generated` alone matches every directory that `build/generated` matches. */
private const val LEGACY_DEFAULT_EXCLUDED_PATH_FRAGMENTS = "build/generated,generated"

internal fun interface ArchUnitLensSettingsListener {
    fun settingsChanged()
}

@field:Topic.AppLevel
internal val ARCH_UNIT_LENS_SETTINGS_CHANGED = Topic.create(
    "ArchUnit Lens settings changed",
    ArchUnitLensSettingsListener::class.java,
)

/** The rule family values and the exclusions, the values that a project can replace with its own. */
internal fun ArchUnitLensSettingsState.ruleValues(): List<Any> = inspectionPreferences() + excludedPathFragments

private fun ArchUnitLensSettingsState.inspectionPreferences(): List<Boolean> = listOf(
    classNamingRulesEnabled,
    dependencyRulesEnabled,
    annotationRulesEnabled,
    interfaceRulesEnabled,
    memberDeclarationRulesEnabled,
)

private fun ArchUnitLensSettingsState.overviewPreferences(): List<Boolean> = listOf(
    showSupportedRulesInOverview,
    showUnsupportedRulesInOverview,
    showUnconfirmedRulesInOverview,
    showDiagnosticsInOverview,
)

internal fun ArchUnitLensSettingsState.copy(): ArchUnitLensSettingsState = ArchUnitLensSettingsState().also {
    it.classNamingRulesEnabled = classNamingRulesEnabled
    it.dependencyRulesEnabled = dependencyRulesEnabled
    it.annotationRulesEnabled = annotationRulesEnabled
    it.interfaceRulesEnabled = interfaceRulesEnabled
    it.memberDeclarationRulesEnabled = memberDeclarationRulesEnabled
    it.showSupportedRulesInOverview = showSupportedRulesInOverview
    it.showUnsupportedRulesInOverview = showUnsupportedRulesInOverview
    it.showUnconfirmedRulesInOverview = showUnconfirmedRulesInOverview
    it.showDiagnosticsInOverview = showDiagnosticsInOverview
    it.excludedPathFragments = excludedPathFragments
    it.showRuleStatusInRuleFiles = showRuleStatusInRuleFiles
    it.showEvaluationStatusBanner = showEvaluationStatusBanner
}
