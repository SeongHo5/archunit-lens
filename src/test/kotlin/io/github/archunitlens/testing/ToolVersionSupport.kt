package io.github.archunitlens.testing

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.module.Module
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.ProjectJdkTable
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/**
 * Registers a JDK with the home of the test run whose version string is [versionString], until [disposable] is disposed.
 * The classes of `java.*` stay those of the test run; only the version that the project model reports differs. [create]
 * makes the SDK from its name and home, a JDK by default.
 */
fun registerTestJdk(
    disposable: Disposable,
    name: String,
    versionString: String,
    create: (name: String, home: String) -> Sdk = { sdkName, home -> JavaSdk.getInstance().createJdk(sdkName, home, false) },
): Sdk {
    val sdk = create(name, System.getProperty("java.home"))
    val modificator = sdk.sdkModificator
    modificator.versionString = versionString
    runWriteAction {
        modificator.commitChanges()
        ProjectJdkTable.getInstance().addJdk(sdk, disposable)
    }
    return sdk
}

/** Runs [action] with [sdk] as the SDK of this module and restores the SDK the module had before. */
fun <T> Module.withSdk(
    sdk: Sdk,
    action: () -> T,
): T {
    val original = ModuleRootManager.getInstance(this).sdk
    ModuleRootModificationUtil.setModuleSdk(this, sdk)
    IndexingTestUtil.waitUntilIndexesAreReady(project)
    try {
        return action()
    } finally {
        ModuleRootModificationUtil.setModuleSdk(this, original)
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }
}

/**
 * Attaches [jar] to this module as library [name] and waits until it is indexed. The library is detached when
 * [disposable] or the returned [Disposable] is disposed, whichever comes first.
 */
fun Module.addJarLibrary(
    disposable: Disposable,
    name: String,
    jar: File,
): Disposable {
    check(jar.isFile) { "The JAR $jar does not exist" }
    VfsRootAccess.allowRootAccess(disposable, jar.parent)
    val library = Disposer.newDisposable(disposable, "library $name")
    PsiTestUtil.addLibrary(library, this, name, jar.parent, jar.name)
    IndexingTestUtil.waitUntilIndexesAreReady(project)
    return library
}

/** Runs [action] with [jar] attached to this module as library [name], see [addJarLibrary]. */
fun <T> Module.withJarLibrary(
    disposable: Disposable,
    name: String,
    jar: File,
    action: () -> T,
): T {
    val library = addJarLibrary(disposable, name, jar)
    try {
        return action()
    } finally {
        removeCompiledLibrary(library)
    }
}

/**
 * Writes a JAR that holds what identifies an ArchUnit JAR: an empty `ClassFileImporter` class and a manifest with
 * [title] and [version].
 */
fun archUnitLookalikeJar(
    version: String,
    title: String = "com.tngtech.archunit",
): File {
    val jar = FileUtil.createTempDirectory("archunitlens-lookalike", null, true).resolve("archunit-$version.jar")
    writeArchUnitLookalikeJar(jar, archUnitManifest(version, title))
    return jar
}

/** The manifest text of an ArchUnit JAR of [version]. */
fun archUnitManifest(
    version: String,
    title: String = "com.tngtech.archunit",
): String = "Manifest-Version: 1.0\r\nImplementation-Title: $title\r\nImplementation-Version: $version\r\n\r\n"

/** Writes to [jar] an empty `ClassFileImporter` class and [manifest] as it is, which need not be a valid manifest. */
fun writeArchUnitLookalikeJar(
    jar: File,
    manifest: String,
) {
    JarOutputStream(Files.newOutputStream(jar.toPath())).use { output ->
        output.putNextEntry(JarEntry(JarFile.MANIFEST_NAME))
        output.write(manifest.toByteArray(Charsets.UTF_8))
        output.closeEntry()
        val className = "com/tngtech/archunit/core/importer/ClassFileImporter"
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, className, null, "java/lang/Object", null)
        writer.visitEnd()
        output.putNextEntry(JarEntry("$className.class"))
        output.write(writer.toByteArray())
        output.closeEntry()
    }
}
