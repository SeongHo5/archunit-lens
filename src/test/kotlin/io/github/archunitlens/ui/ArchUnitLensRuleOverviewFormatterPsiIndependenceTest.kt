package io.github.archunitlens.ui

import junit.framework.TestCase
import org.jetbrains.org.objectweb.asm.ClassReader
import org.jetbrains.org.objectweb.asm.ClassVisitor
import org.jetbrains.org.objectweb.asm.Opcodes
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarFile

/**
 * Enforces that the Rule Overview formatter stays free of PSI types, so it renders resolved rows only.
 *
 * Every class compiled from the formatter's source file is checked, selected by its `SourceFile` attribute rather than
 * by its name: Kotlin places nested, lambda, `$WhenMappings`, and inlined copies of classes in the file's package with
 * that attribute, and `invokedynamic` lambdas are methods of the class itself. Every type a class file references
 * (instructions, descriptors, generic signatures, annotations) is a `CONSTANT_Utf8` entry of its constant pool.
 */
class ArchUnitLensRuleOverviewFormatterPsiIndependenceTest : TestCase() {
    fun testFormatterClassesReferenceNoPsiType() {
        val formatter = ArchUnitLensRuleOverviewFormatter::class.java
        val compiled = classFilesInPackageOf(formatter).filterValues { sourceFileOf(it) == FORMATTER_SOURCE_FILE }
        assertTrue("the formatter class must be among ${compiled.keys}", formatter.name in compiled.keys)

        val constants = compiled.mapValues { (_, bytes) -> utf8Constants(bytes) }
        assertTrue(
            "the constant pool reader must see the formatter's own rule model references",
            constants.getValue(formatter.name).any { "io/github/archunitlens/rules/DiscoveredArchRule" in it },
        )
        val psiReferences = constants
            .mapValues { (_, utf8) -> utf8.filter { PSI_PACKAGE in it } }
            .filterValues { it.isNotEmpty() }
        assertTrue(
            "classes compiled from $FORMATTER_SOURCE_FILE reference com.intellij.psi types: $psiReferences; " +
                "resolve PSI before the formatter is called and pass plain values",
            psiReferences.isEmpty(),
        )
    }

    private fun classFilesInPackageOf(type: Class<*>): Map<String, ByteArray> {
        val packagePath = type.packageName.replace('.', '/')
        // The platform test class loader reports no code source, so the class file's own URL locates the package.
        val classFile = checkNotNull(type.classLoader.getResource("$packagePath/${type.simpleName}.class"))
        val entries: Map<String, ByteArray> =
            when (classFile.protocol) {
                "file" -> Files.list(Path.of(classFile.toURI()).parent).use { files ->
                    files.toList().associate { "$packagePath/${it.fileName}" to Files.readAllBytes(it) }
                }
                "jar" -> JarFile(Path.of(URI(classFile.path.substringBefore("!/"))).toFile()).use { jar ->
                    jar.entries().toList()
                        .filter { it.name.substringBeforeLast('/') == packagePath }
                        .associate { it.name to jar.getInputStream(it).use { input -> input.readBytes() } }
                }
                else -> error("unsupported class file location $classFile")
            }
        return entries
            .filterKeys { it.endsWith(".class") }
            .mapKeys { (path, _) -> path.removeSuffix(".class").replace('/', '.') }
    }

    private fun sourceFileOf(classFile: ByteArray): String? {
        var sourceFile: String? = null
        ClassReader(classFile).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitSource(source: String?, debug: String?) {
                    sourceFile = source
                }
            },
            ClassReader.SKIP_CODE or ClassReader.SKIP_FRAMES,
        )
        return sourceFile
    }

    /** Reads the `CONSTANT_Utf8` entries of a class file (JVMS 4.4). */
    private fun utf8Constants(classFile: ByteArray): List<String> {
        val input = DataInputStream(ByteArrayInputStream(classFile))
        input.skipBytes(8)
        val count = input.readUnsignedShort()
        val utf8 = mutableListOf<String>()
        var index = 1
        while (index < count) {
            when (val tag = input.readUnsignedByte()) {
                1 -> utf8 += input.readUTF()
                7, 8, 16, 19, 20 -> input.skipBytes(2)
                15 -> input.skipBytes(3)
                3, 4, 9, 10, 11, 12, 17, 18 -> input.skipBytes(4)
                5, 6 -> {
                    input.skipBytes(8)
                    index++
                }
                else -> fail("unknown constant pool tag $tag at entry $index")
            }
            index++
        }
        return utf8
    }

    private companion object {
        const val FORMATTER_SOURCE_FILE = "ArchUnitLensRuleOverviewFormatter.kt"
        const val PSI_PACKAGE = "com/intellij/psi/"
    }
}
