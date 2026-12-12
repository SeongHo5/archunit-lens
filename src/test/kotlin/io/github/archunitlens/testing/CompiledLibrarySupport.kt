package io.github.archunitlens.testing

import com.intellij.openapi.Disposable
import com.intellij.openapi.module.Module
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** One class of a generated library JAR: its internal name, superclass, and `@ArchTest ArchRule` fields. */
data class CompiledClass(
    val internalName: String,
    val superName: String = "java/lang/Object",
    val archTestRuleFields: List<String> = emptyList(),
)

/**
 * Writes [classes] into a JAR, attaches it to [this] module as library [name], and waits until it is indexed. The
 * library is detached when [disposable] or the returned [Disposable] is disposed, whichever comes first.
 */
fun Module.addCompiledLibrary(
    disposable: Disposable,
    name: String,
    classes: List<CompiledClass>,
): Disposable {
    val directory = FileUtil.createTempDirectory("archunitlens-$name", null, true).toPath()
    JarOutputStream(Files.newOutputStream(directory.resolve("$name.jar"))).use { output ->
        classes.forEach { compiledClass ->
            output.putNextEntry(JarEntry("${compiledClass.internalName}.class"))
            output.write(compiledClass.bytes())
            output.closeEntry()
        }
    }
    VfsRootAccess.allowRootAccess(disposable, directory.toString())
    val library = Disposer.newDisposable(disposable, "library $name")
    PsiTestUtil.addLibrary(library, this, name, directory.toString(), "$name.jar")
    IndexingTestUtil.waitUntilIndexesAreReady(project)
    return library
}

/** Detaches the library that [addCompiledLibrary] returned as [library] and waits until the index follows. */
fun Module.removeCompiledLibrary(library: Disposable) {
    Disposer.dispose(library)
    IndexingTestUtil.waitUntilIndexesAreReady(project)
}

private fun CompiledClass.bytes(): ByteArray {
    val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
    writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, superName, null)
    archTestRuleFields.forEach { fieldName ->
        val field = writer.visitField(
            Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL,
            fieldName,
            "Lcom/tngtech/archunit/lang/ArchRule;",
            null,
            null,
        )
        field.visitAnnotation("Lcom/tngtech/archunit/junit/ArchTest;", true).visitEnd()
        field.visitEnd()
    }
    writer.visitEnd()
    return writer.toByteArray()
}
