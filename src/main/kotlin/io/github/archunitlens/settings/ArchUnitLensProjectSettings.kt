package io.github.archunitlens.settings

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.util.messages.Topic

/**
 * Rule family values and scan exclusions that a project stores for itself in `.idea/archUnitLens.xml`, so that a team
 * can share them. They hold only while [ArchUnitLensProjectSettingsState.useProjectSettings] is on; otherwise the
 * project follows the application values of [ArchUnitLensSettings]. Read them through [archUnitLensSettingsFor].
 */
@Service(Service.Level.PROJECT)
@State(name = "ArchUnitLensProjectSettings", storages = [Storage("archUnitLens.xml")])
class ArchUnitLensProjectSettings(private val project: Project) : PersistentStateComponent<ArchUnitLensProjectSettingsState> {
    @Volatile
    private var currentState = ArchUnitLensProjectSettingsState()

    override fun getState(): ArchUnitLensProjectSettingsState = currentState

    @Volatile
    private var initialized = false

    /** Whether the project used its own values when it was last refreshed; read and written on the EDT after initialization. */
    @Volatile
    private var usedProjectSettings = currentState.useProjectSettings

    /**
     * The rule values that held for the project when it was last refreshed, including the application values it
     * followed then. A change compares with these and not with the application values of now, which may already hold a
     * loaded change whose refresh is still queued. Read and written on the EDT after initialization.
     */
    @Volatile
    private var refreshedRuleValues: List<Any> = emptyList()

    override fun initializeComponent() {
        usedProjectSettings = currentState.useProjectSettings
        refreshedRuleValues = currentState.ruleValues(service<ArchUnitLensSettings>().state)
        initialized = true
    }

    /**
     * Installs [state] loaded from `.idea/archUnitLens.xml`, trimming the exclusion value.
     *
     * After initialization, for example when a VCS update changes the file while the project is open, a loaded state
     * that changes the values holding for the project takes the same refresh path as [update]. The platform may call
     * this off the EDT, so the refresh runs on the EDT. The load during service creation does not refresh because no
     * consumer can have read the defaults before [initializeComponent] returns.
     */
    override fun loadState(state: ArchUnitLensProjectSettingsState) {
        state.excludedPathFragments = state.excludedPathFragments.trim()
        currentState = state
        if (!initialized) return
        val application = ApplicationManager.getApplication()
        if (application.isDispatchThread) {
            publishPendingChange()
        } else {
            application.invokeLater({ publishPendingChange() }, ModalityState.any(), project.disposed)
        }
    }

    internal fun update(change: (ArchUnitLensProjectSettingsState) -> Unit) {
        ApplicationManager.getApplication().assertIsDispatchThread()
        currentState = currentState.copy().also(change)
        publishPendingChange()
    }

    /**
     * Called on the EDT when the application rule values change to [ruleValues]. Returns whether the project followed
     * the application values when it was last refreshed, and if so records [ruleValues] as refreshed, because the
     * caller refreshes the project.
     */
    internal fun applicationRuleValuesChanged(ruleValues: List<Any>): Boolean {
        if (usedProjectSettings) return false
        refreshedRuleValues = ruleValues
        return true
    }

    private fun publishPendingChange() {
        val previous = refreshedRuleValues
        val updated = currentState.ruleValues(service<ArchUnitLensSettings>().state)
        usedProjectSettings = currentState.useProjectSettings
        refreshedRuleValues = updated
        if (previous == updated || project.isDisposed) return
        DaemonCodeAnalyzer.getInstance(project).restart("ArchUnit Lens project settings changed")
        project.messageBus.syncPublisher(ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED).settingsChanged()
    }
}

/**
 * XML-serializable project settings state. The rule values default to the application defaults, and the project values
 * are off by default, so a project that never turns them on writes nothing.
 */
class ArchUnitLensProjectSettingsState {
    var useProjectSettings: Boolean = false
    var classNamingRulesEnabled: Boolean = true
    var dependencyRulesEnabled: Boolean = true
    var annotationRulesEnabled: Boolean = true
    var interfaceRulesEnabled: Boolean = true
    var memberDeclarationRulesEnabled: Boolean = true
    var excludedPathFragments: String = DEFAULT_EXCLUDED_PATH_FRAGMENTS
}

/**
 * Returns the settings that hold for [project]: the rule family values and the scan exclusions of the project while it
 * uses its own values, the application values otherwise. The Rule Overview and rule-file display values are always the
 * application values. The default project, behind the Welcome screen and "Settings for New Projects", has no values of
 * its own. Callers only read the result.
 */
internal fun archUnitLensSettingsFor(project: Project): ArchUnitLensSettingsState {
    val application = service<ArchUnitLensSettings>().state
    if (project.isDefault) return application
    val own = project.service<ArchUnitLensProjectSettings>().state
    if (!own.useProjectSettings) return application
    return application.copy().also {
        it.classNamingRulesEnabled = own.classNamingRulesEnabled
        it.dependencyRulesEnabled = own.dependencyRulesEnabled
        it.annotationRulesEnabled = own.annotationRulesEnabled
        it.interfaceRulesEnabled = own.interfaceRulesEnabled
        it.memberDeclarationRulesEnabled = own.memberDeclarationRulesEnabled
        it.excludedPathFragments = own.excludedPathFragments
    }
}

/** Published on the bus of one project when the rule family values or the scan exclusions that hold for it change. */
@field:Topic.ProjectLevel
internal val ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED = Topic.create(
    "ArchUnit Lens project settings changed",
    ArchUnitLensSettingsListener::class.java,
)

/** The rule family values and the exclusions that hold for a project with this state, given the [application] values. */
private fun ArchUnitLensProjectSettingsState.ruleValues(application: ArchUnitLensSettingsState): List<Any> = if (useProjectSettings) {
    inspectionPreferences() + excludedPathFragments
} else {
    application.ruleValues()
}

private fun ArchUnitLensProjectSettingsState.inspectionPreferences(): List<Boolean> = listOf(
    classNamingRulesEnabled,
    dependencyRulesEnabled,
    annotationRulesEnabled,
    interfaceRulesEnabled,
    memberDeclarationRulesEnabled,
)

/** Whether the state differs from the default state, which a project that never stored values of its own has. */
internal fun ArchUnitLensProjectSettingsState.hasOwnValues(): Boolean = allValues() != ArchUnitLensProjectSettingsState().allValues()

private fun ArchUnitLensProjectSettingsState.allValues(): List<Any> = listOf(useProjectSettings) + inspectionPreferences() + excludedPathFragments

internal fun ArchUnitLensProjectSettingsState.copy(): ArchUnitLensProjectSettingsState = ArchUnitLensProjectSettingsState().also {
    it.useProjectSettings = useProjectSettings
    it.classNamingRulesEnabled = classNamingRulesEnabled
    it.dependencyRulesEnabled = dependencyRulesEnabled
    it.annotationRulesEnabled = annotationRulesEnabled
    it.interfaceRulesEnabled = interfaceRulesEnabled
    it.memberDeclarationRulesEnabled = memberDeclarationRulesEnabled
    it.excludedPathFragments = excludedPathFragments
}
