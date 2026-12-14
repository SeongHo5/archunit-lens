package io.github.archunitlens.testing

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.service
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.JDOMUtil
import com.intellij.util.xmlb.XmlSerializer
import io.github.archunitlens.settings.ArchUnitLensProjectSettings
import io.github.archunitlens.settings.ArchUnitLensProjectSettingsState
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.ArchUnitLensSettingsState
import org.junit.Assert.assertEquals

/**
 * Loads the default [ArchUnitLensSettings] state for the rest of the test and loads the state found before the test
 * again when [testDisposable] is disposed. The settings are an application service that every test of the run
 * shares, so values a test sets, also by changing the loaded state object in place, must not reach the next test.
 *
 * Call it from `setUp` after `super.setUp()` with the test's root disposable. The restore asserts that every
 * persisted value equals its value before the test.
 */
fun useDefaultSettingsUntilDisposed(testDisposable: Disposable) {
    val settings = service<ArchUnitLensSettings>()
    val original = settings.state
    val before = persistedValues(original)
    settings.loadState(ArchUnitLensSettingsState())
    Disposer.register(testDisposable) {
        settings.loadState(original)
        assertEquals("ArchUnit Lens settings after the test", before, persistedValues(settings.state))
    }
}

/**
 * Loads the default [ArchUnitLensProjectSettings] state of [project] for the rest of the test and loads the state found
 * before the test again when [testDisposable] is disposed. The light test project is reused by the following tests, so
 * project values a test sets must not reach them. The restore asserts that every persisted value equals its value
 * before the test.
 */
fun useDefaultProjectSettingsUntilDisposed(project: Project, testDisposable: Disposable) {
    val settings = project.service<ArchUnitLensProjectSettings>()
    val original = settings.state
    val before = persistedValues(original)
    settings.loadState(ArchUnitLensProjectSettingsState())
    Disposer.register(testDisposable) {
        settings.loadState(original)
        assertEquals("ArchUnit Lens project settings after the test", before, persistedValues(settings.state))
    }
}

/**
 * Asserts when [testDisposable] is disposed that the content, source, and excluded roots and the order entries of
 * this module equal those found now. The light project and its module are reused by the following tests, so a test
 * that changes them must undo the change in `finally` or in its own disposal, which runs before this check.
 */
fun Module.assertRootsRestoredWhenDisposed(testDisposable: Disposable) {
    val before = rootLayout()
    Disposer.register(testDisposable) {
        if (!isDisposed) assertEquals("Roots of module $name after the test", before, rootLayout())
    }
}

private fun persistedValues(state: Any): String = JDOMUtil.write(XmlSerializer.serialize(state))

private fun Module.rootLayout(): String {
    val roots = ModuleRootManager.getInstance(this)
    return listOf(
        "content" to roots.contentRootUrls.toList(),
        "source" to roots.getSourceRootUrls(true).toList(),
        "excluded" to roots.excludeRootUrls.toList(),
        "order entries" to roots.orderEntries.map { it.presentableName },
    ).joinToString("\n") { (kind, entries) -> "$kind: ${entries.sorted()}" }
}
