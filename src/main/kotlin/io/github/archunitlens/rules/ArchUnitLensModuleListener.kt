package io.github.archunitlens.rules

import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.ModuleListener
import com.intellij.openapi.project.Project
import com.intellij.util.Function

/**
 * Drops the scan snapshot of [ArchRuleProjectService] when a module is added, removed, or renamed. The snapshot stores
 * the module of an execution path by name, and its module classpaths are keyed by that name, so it must not outlive a
 * change of the module set or of a module name. It must not rely on the platform to raise the PSI modification count
 * for that, which IntelliJ IDEA does today for a rename.
 *
 * Registered in `plugin.xml` as a project listener, so the platform connects it and drops it with the project and on
 * plugin unload. It reads the service only when the service exists: without one there is no snapshot to drop.
 */
class ArchUnitLensModuleListener : ModuleListener {
    override fun modulesAdded(
        project: Project,
        modules: List<Module>,
    ) {
        moduleStructureChanged(project)
    }

    override fun moduleRemoved(
        project: Project,
        module: Module,
    ) {
        moduleStructureChanged(project)
    }

    override fun modulesRenamed(
        project: Project,
        modules: List<Module>,
        oldNameProvider: Function<in Module, String>,
    ) {
        moduleStructureChanged(project)
    }

    private fun moduleStructureChanged(project: Project) {
        project.serviceIfCreated<ArchRuleProjectService>()?.moduleStructureChanged()
    }
}
