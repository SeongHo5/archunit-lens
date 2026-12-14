package io.github.archunitlens.settings

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.State
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.JDOMUtil
import com.intellij.openapi.util.io.FileUtil
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.XmlSerializer
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ArchUnitLensProjectSettingsTest : BasePlatformTestCase() {
    private val projectSettings: ArchUnitLensProjectSettings get() = project.service()

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
    }

    fun testProjectStateIsStoredInTheSharedProjectFile() {
        val state = ArchUnitLensProjectSettings::class.java.getAnnotation(State::class.java)

        assertEquals("ArchUnitLensProjectSettings", state.name)
        assertEquals("archUnitLens.xml", state.storages.single().value)
    }

    fun testApplicationValuesHoldUntilTheProjectUsesItsOwn() {
        val application = service<ArchUnitLensSettings>().state
        projectSettings.update {
            it.dependencyRulesEnabled = false
            it.excludedPathFragments = "gen"
        }

        assertSame(application, archUnitLensSettingsFor(project))

        projectSettings.update { it.useProjectSettings = true }
        val holding = archUnitLensSettingsFor(project)

        assertFalse(holding.dependencyRulesEnabled)
        assertTrue(holding.classNamingRulesEnabled)
        assertEquals("gen", holding.excludedPathFragments)
        assertTrue(application.dependencyRulesEnabled)
        assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, application.excludedPathFragments)
        assertSame(application, archUnitLensSettingsFor(ProjectManager.getInstance().defaultProject))
    }

    fun testDisplayValuesStayApplicationValuesWhileTheProjectUsesItsOwn() {
        projectSettings.update { it.useProjectSettings = true }
        service<ArchUnitLensSettings>().update {
            it.showSupportedRulesInOverview = false
            it.showUnsupportedRulesInOverview = false
            it.showDiagnosticsInOverview = false
            it.showRuleStatusInRuleFiles = false
        }

        val holding = archUnitLensSettingsFor(project)

        assertFalse(holding.showSupportedRulesInOverview)
        assertFalse(holding.showUnsupportedRulesInOverview)
        assertFalse(holding.showDiagnosticsInOverview)
        assertFalse(holding.showRuleStatusInRuleFiles)
    }

    fun testProjectValuesHoldOnlyForTheProjectThatUsesThemAndAreWrittenToItsProjectDirectory() {
        val directory = FileUtil.createTempDirectory("archUnitLens", "project").toPath()
        Disposer.register(testRootDisposable) { directory.toFile().deleteRecursively() }
        Files.createDirectories(directory.resolve(".idea"))
        val other = PlatformTestUtil.loadAndOpenProject(directory, testRootDisposable)
        val storedFile = directory.resolve(".idea/archUnitLens.xml")

        projectSettings.update {
            it.useProjectSettings = true
            it.classNamingRulesEnabled = false
            it.excludedPathFragments = "gen"
        }

        assertFalse(archUnitLensSettingsFor(project).classNamingRulesEnabled)
        assertTrue(archUnitLensSettingsFor(other).classNamingRulesEnabled)
        assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, archUnitLensSettingsFor(other).excludedPathFragments)

        PlatformTestUtil.saveProject(other, true)
        assertFalse("A project that keeps the defaults writes nothing", Files.exists(storedFile))

        other.service<ArchUnitLensProjectSettings>().update {
            it.useProjectSettings = true
            it.dependencyRulesEnabled = false
        }
        PlatformTestUtil.saveProject(other, true)

        val component = JDOMUtil.load(storedFile).getChildren("component").single { it.getAttributeValue("name") == "ArchUnitLensProjectSettings" }
        val stored = XmlSerializer.deserialize(component, ArchUnitLensProjectSettingsState::class.java)
        assertTrue(stored.useProjectSettings)
        assertFalse(stored.dependencyRulesEnabled)
        assertTrue(stored.classNamingRulesEnabled)
        assertFalse(archUnitLensSettingsFor(other).dependencyRulesEnabled)
        assertTrue(archUnitLensSettingsFor(project).dependencyRulesEnabled)
    }

    fun testApplicationChangeDoesNotCreateTheProjectValuesOfOtherOpenProjects() {
        val directory = FileUtil.createTempDirectory("archUnitLens", "project").toPath()
        Disposer.register(testRootDisposable) { directory.toFile().deleteRecursively() }
        val other = PlatformTestUtil.loadAndOpenProject(directory, testRootDisposable)
        assertNull(other.serviceIfCreated<ArchUnitLensProjectSettings>())
        myFixture.configureByText("Plain.java", "class Plain {}")
        myFixture.doHighlighting()
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl

        service<ArchUnitLensSettings>().update { it.dependencyRulesEnabled = false }

        assertNull(other.serviceIfCreated<ArchUnitLensProjectSettings>())
        assertFalse("A project that follows the application values is refreshed", daemon.isAllAnalysisFinished(myFixture.file))
    }

    fun testChangeRefreshesTheProjectOnlyWhenTheValuesHoldingForItChange() {
        myFixture.configureByText("Plain.java", "class Plain {}")
        myFixture.doHighlighting()
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        val published = subscribeToProjectSettingsChanges()
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))

        projectSettings.update { it.interfaceRulesEnabled = false }
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(0, published.get())

        projectSettings.update { it.useProjectSettings = true }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(1, published.get())

        myFixture.doHighlighting()
        projectSettings.update { it.excludedPathFragments = "gen" }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(2, published.get())

        myFixture.doHighlighting()
        service<ArchUnitLensSettings>().update {
            it.dependencyRulesEnabled = false
            it.excludedPathFragments = "other"
        }
        assertTrue("Application rule values do not hold for the project", daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(2, published.get())

        service<ArchUnitLensSettings>().update { it.showRuleStatusInRuleFiles = false }
        assertFalse("The rule-file status display is an application value", daemon.isAllAnalysisFinished(myFixture.file))

        myFixture.doHighlighting()
        projectSettings.update {
            it.useProjectSettings = false
            it.interfaceRulesEnabled = true
        }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(3, published.get())

        myFixture.doHighlighting()
        service<ArchUnitLensSettings>().update { it.dependencyRulesEnabled = true }
        assertFalse("Application rule values hold for the project again", daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(3, published.get())
    }

    fun testOptInBeforeAQueuedApplicationRefreshComparesWithTheValuesTheProjectWasRefreshedWith() {
        myFixture.configureByText("Plain.java", "class Plain {}")
        myFixture.doHighlighting()
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        val published = subscribeToProjectSettingsChanges()

        val loaded = ArchUnitLensSettingsState().also { it.dependencyRulesEnabled = false }
        ApplicationManager.getApplication().executeOnPooledThread { service<ArchUnitLensSettings>().loadState(loaded) }.get(10, TimeUnit.SECONDS)
        assertTrue("The application refresh is still queued", daemon.isAllAnalysisFinished(myFixture.file))

        projectSettings.update {
            it.useProjectSettings = true
            it.dependencyRulesEnabled = false
        }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(1, published.get())

        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals(1, published.get())
    }

    fun testStateLoadedFromTheProjectFileRefreshesLikeAnApply() {
        myFixture.configureByText("Plain.java", "class Plain {}")
        myFixture.doHighlighting()
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        val published = subscribeToProjectSettingsChanges()

        projectSettings.loadState(storedState("""<option name="excludedPathFragments" value=" gen " />"""))
        assertEquals("gen", projectSettings.state.excludedPathFragments)
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(0, published.get())

        projectSettings.loadState(
            storedState("""<option name="useProjectSettings" value="true" /><option name="excludedPathFragments" value="gen" />"""),
        )
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(1, published.get())

        projectSettings.loadState(
            storedState("""<option name="useProjectSettings" value="true" /><option name="excludedPathFragments" value="gen" />"""),
        )
        assertEquals(1, published.get())
    }

    fun testStoredLegacyApplicationExclusionDefaultIsKeptAsProjectValue() {
        projectSettings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,generated" />"""))

        assertEquals("build/generated,generated", projectSettings.state.excludedPathFragments)
    }

    fun testLoadStateOffTheEdtRefreshesOnTheEdt() {
        val threads = CopyOnWriteArrayList<Boolean>()
        project.messageBus.connect(testRootDisposable).subscribe(
            ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener { threads += ApplicationManager.getApplication().isDispatchThread },
        )

        ApplicationManager.getApplication().executeOnPooledThread {
            projectSettings.loadState(
                ArchUnitLensProjectSettingsState().also {
                    it.useProjectSettings = true
                    it.memberDeclarationRulesEnabled = false
                },
            )
        }.get(10, TimeUnit.SECONDS)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(listOf(true), threads.toList())
    }

    fun testLoadStateBeforeInitializationDoesNotRefresh() {
        val settings = ArchUnitLensProjectSettings(project)
        val published = subscribeToProjectSettingsChanges()
        val changed = ArchUnitLensProjectSettingsState().also {
            it.useProjectSettings = true
            it.dependencyRulesEnabled = false
        }

        settings.loadState(changed)
        assertEquals(0, published.get())

        settings.initializeComponent()
        settings.loadState(changed.copy())
        assertEquals(0, published.get())

        settings.loadState(ArchUnitLensProjectSettingsState())
        assertEquals(1, published.get())
    }

    private fun subscribeToProjectSettingsChanges(): AtomicInteger {
        val published = AtomicInteger()
        project.messageBus.connect(testRootDisposable).subscribe(
            ARCH_UNIT_LENS_PROJECT_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener { published.incrementAndGet() },
        )
        return published
    }

    /** Deserializes the component element of `.idea/archUnitLens.xml` the way the platform does before calling `loadState`. */
    private fun storedState(options: String): ArchUnitLensProjectSettingsState = XmlSerializer.deserialize(
        JDOMUtil.load("""<component name="ArchUnitLensProjectSettings">$options</component>"""),
        ArchUnitLensProjectSettingsState::class.java,
    )
}
