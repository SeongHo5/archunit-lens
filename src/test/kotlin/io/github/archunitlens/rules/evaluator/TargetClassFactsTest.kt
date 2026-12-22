package io.github.archunitlens.rules.evaluator

import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiModifier
import com.intellij.psi.impl.light.LightPsiClassBuilder
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.CLASS_PREDICATE_LEAVES
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.CodeAccessTarget
import io.github.archunitlens.rules.DslArgumentReader
import io.github.archunitlens.rules.DslArguments
import io.github.archunitlens.rules.DslRead
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.TypeLookup
import org.jetbrains.org.objectweb.asm.AnnotationVisitor
import org.jetbrains.org.objectweb.asm.ClassReader
import org.jetbrains.org.objectweb.asm.ClassVisitor
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/**
 * Issue #167: the target of a dependency is any class that Java code names, so a target leaf meets compiled classes of
 * the JDK and of libraries, and classes that another JVM language declares, such as Kotlin light classes, not only the
 * Java sources that a selector meets. Each row of the class predicate table, which every target position takes, is
 * evaluated on such classes with arguments derived from each class. A verdict must be the one ArchUnit 1.4.1 reads from
 * the class file, or `null`; never another one. A rule that allows only some targets reports each `false`, so a fact that
 * is not proven is `null` in both polarities of a leaf, never the `false` of the positive one.
 *
 * What ArchUnit reads comes from the bytes of each class, read here with ASM the way ArchUnit's `JavaClassProcessor`
 * imports a class ([ArchUnitClassFile]), independently of the PSI. The `dependencyRule/compiledTargets` oracle scenario
 * pins some of the same JDK facts with real ArchUnit.
 */
class TargetClassFactsTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    fun testEveryTargetRowIsDecidedAsArchUnitDecidesOrNotAtAllOnCompiledJdkClasses() {
        val classFiles = ArchUnitClassFile.Reader { internalName ->
            ClassLoader.getSystemResourceAsStream("$internalName.class")?.use { it.readBytes() }
        }
        val decided = JDK_CLASSES.sumOf { binaryName -> assertRowsAgree(binaryName, classFiles) }

        assertTrue("only $decided verdicts decided", decided > JDK_CLASSES.size * CLASS_PREDICATE_LEAVES.size)
        // javac marks an enum abstract when a constant body implements its abstract method; a compiled enum shows no body.
        assertEquals(true, verdict("java.util.Locale\$IsoCountryCode", PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, expected = true)))
        assertEquals(true, verdict("java.awt.Component\$AccessibleAWTComponent", PredicateExpr.HavePosition(ClassPosition.INNER, expected = true)))
    }

    /**
     * Class files that javac would not write: a member interface whose `InnerClasses` entry is not `static`, and a
     * `protected` member class, whose class flags say `public`. Annotations of either retention count. A synthetic class
     * file is a compiled class too, whose stub does not say that it is synthetic.
     */
    fun testEveryTargetRowIsDecidedAsArchUnitDecidesOrNotAtAllOnCompiledLibraryClasses() {
        val library = libraryClasses()
        addLibrary(library)
        val classFiles = ArchUnitClassFile.Reader { internalName ->
            library[internalName] ?: ClassLoader.getSystemResourceAsStream("$internalName.class")?.use { it.readBytes() }
        }
        val decided = LIBRARY_CLASSES.sumOf { binaryName -> assertRowsAgree(binaryName, classFiles) }

        assertTrue("only $decided verdicts decided", decided > LIBRARY_CLASSES.size * CLASS_PREDICATE_LEAVES.size)
        assertEquals(true, verdict("lib.Mode", PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, expected = true)))
        assertEquals(false, verdict("lib.Outer\$Bare", PredicateExpr.HaveModifier(ClassModifier.STATIC, expected = true)))
        assertEquals(true, verdict("lib.Outer\$Prot", PredicateExpr.HaveVisibility(ClassVisibility.PROTECTED, expected = true)))
        assertEquals(true, verdict("lib.Rec", PredicateExpr.HaveModifier(ClassModifier.STATIC, expected = true)))
        assertEquals(true, verdict("lib.Marked", PredicateExpr.AreAnnotatedWith("lib.ClassRetained")))
        assertEquals(true, verdict("lib.Marked", PredicateExpr.AreMetaAnnotatedWith("lib.Meta", expected = true)))
        assertNull(verdict("lib.Synth", PredicateExpr.HaveModifier(ClassModifier.SYNTHETIC, expected = true)))
        // The library lacks the supertypes and the annotation of `lib.Orphan`.
        listOf(
            PredicateExpr.AreAssignableTo("lib.Impl", expected = true),
            PredicateExpr.Implement("java.lang.Runnable", expected = true),
            PredicateExpr.AreMetaAnnotatedWith("lib.Meta", expected = true),
            PredicateExpr.AreAnnotatedWith("gone.Mark"),
        ).forEach { predicate -> assertNull("$predicate", verdict("lib.Orphan", predicate)) }
        assertEquals(false, verdict("lib.Orphan", PredicateExpr.AreAnnotatedWith("lib.ClassRetained")))
    }

    /**
     * A Java source that is not complete, such as one that uses a generated class that is not indexed yet. The leaves that
     * read the part that does not resolve are undecided on the class and on its subclass, and the others are decided.
     */
    fun testAFactThatDoesNotResolveIsUndecidedInBothPolarities() {
        addLibrary(libraryClasses())
        myFixture.addFileToProject(
            "com/example/Broken.java",
            """
            package com.example;
            class NoSuperclass extends Generated {}
            class Subclass extends NoSuperclass {}
            class NoInterface implements GeneratedPort {}
            interface NoParent extends GeneratedPort {}
            @GeneratedMark class NoAnnotation {}
            class Complete implements Runnable { public void run() {} }
            """.trimIndent(),
        )
        val inheritance: (PredicateExpr) -> Boolean = { it is PredicateExpr.AreAssignableTo || it is PredicateExpr.Implement }
        mapOf<String, (PredicateExpr) -> Boolean>(
            "NoSuperclass" to inheritance,
            "Subclass" to inheritance,
            "NoInterface" to inheritance,
            "NoParent" to inheritance,
            // Java has no import aliases, so the annotation is none of another simple name, but it may have any meta-annotation.
            "NoAnnotation" to { it is PredicateExpr.AreMetaAnnotatedWith },
            "Complete" to { false },
        ).forEach { (name, readsUnresolved) ->
            val binaryName = "com.example.$name"
            val psiClass = checkNotNull(JavaPsiFacade.getInstance(project).findClass("com.example.$name", GlobalSearchScope.allScope(project)))
            var undecided = 0
            CLASS_PREDICATE_LEAVES.forEach { row ->
                samplePredicates(row.arguments, ArchUnitClassFile.Facts.ofName(binaryName)) { row.convert(it) }.forEach { predicate ->
                    val verdict = decideBothPolarities(psiClass, "com.example", predicate)
                    val holdsAnyway = psiClass.isInterface &&
                        predicate is PredicateExpr.Implement ||
                        predicate is PredicateExpr.AreAssignableTo &&
                        predicate.qualifiedName in setOf(binaryName, "java.lang.Object")
                    if (readsUnresolved(predicate) && !holdsAnyway) {
                        assertNull("$name: $predicate", verdict)
                        undecided++
                    } else if (predicate !is PredicateExpr.AreAssignableFrom) {
                        assertNotNull("$name: $predicate", verdict)
                    }
                }
            }
            assertEquals(name, name != "Complete", undecided > 0)
        }
        val marked = checkNotNull(JavaPsiFacade.getInstance(project).findClass("com.example.NoAnnotation", GlobalSearchScope.allScope(project)))
        assertNull(decideBothPolarities(marked, "com.example", PredicateExpr.AreAnnotatedWith("com.example.generated.GeneratedMark")))
    }

    /**
     * A class that another JVM language declares shows the modifiers and the kind of that language. Only its name and
     * package are certain to be those of its class file, so every other row stays undecided.
     */
    fun testAClassOfAnotherJvmLanguageDecidesOnlyItsNameAndPackage() {
        val foreign = object : LightPsiClassBuilder(myFixture.configureByText("Foreign.kt", "package com.example.kt"), "ForeignTarget") {
            override fun getQualifiedName(): String = "com.example.kt.ForeignTarget"
        }
        foreign.modifierList.addModifier(PsiModifier.PUBLIC)
        foreign.modifierList.addModifier(PsiModifier.FINAL)
        assertEquals(ClassFactSource.FOREIGN, ClassFactSource.of(foreign))

        var decidedNames = 0
        CLASS_PREDICATE_LEAVES.forEach { row ->
            samplePredicates(row.arguments, ArchUnitClassFile.Facts.ofName("com.example.kt.ForeignTarget")) { row.convert(it) }.forEach { predicate ->
                val verdict = decideBothPolarities(foreign, "com.example.kt", predicate)
                if (predicate.readsOnlyNameOrPackage()) {
                    assertNotNull("${row.name}: $predicate", verdict)
                    decidedNames++
                } else {
                    assertNull("${row.name}: $predicate", verdict)
                }
            }
        }
        assertTrue(decidedNames > 0)
    }

    /** Every row with every sample argument for [binaryName]: the number of decided verdicts, each as ArchUnit's. */
    private fun assertRowsAgree(
        binaryName: String,
        classFiles: ArchUnitClassFile.Reader,
    ): Int {
        val psiClass = checkNotNull(findClass(binaryName)) { "$binaryName not found" }
        assertTrue(binaryName, psiClass is PsiCompiledElement)
        val facts = checkNotNull(classFiles.facts(binaryName)) { "no class file for $binaryName" }
        var decided = 0
        val mismatches = mutableListOf<String>()
        CLASS_PREDICATE_LEAVES.forEach { row ->
            samplePredicates(row.arguments, facts) { row.convert(it) }.forEach { predicate ->
                val lens = decideBothPolarities(psiClass, facts.packageName, predicate)
                if (lens != null) {
                    decided++
                    val archUnit = classFiles.verdict(facts, predicate)
                    if (archUnit != null && archUnit != lens) mismatches += "${row.name}: $predicate is $lens, ArchUnit says $archUnit"
                }
            }
        }
        assertEquals(binaryName, emptyList<String>(), mismatches)
        return decided
    }

    /** The verdict of [predicate], after checking that its negation gives the opposite one, or none when it gives none. */
    private fun decideBothPolarities(
        psiClass: PsiClass,
        packageName: String,
        predicate: PredicateExpr,
    ): Boolean? {
        val verdict = ClassSubjectEvaluator.matchesPredicate(psiClass, packageName, predicate, ClassHierarchySession())
        val negated = ClassSubjectEvaluator.matchesPredicate(psiClass, packageName, predicate.negated(), ClassHierarchySession())
        assertEquals("negation of $predicate on ${psiClass.qualifiedName}", verdict?.not(), negated)
        return verdict
    }

    private fun verdict(
        binaryName: String,
        predicate: PredicateExpr,
    ): Boolean? {
        val psiClass = checkNotNull(findClass(binaryName))
        return ClassSubjectEvaluator.matchesPredicate(psiClass, binaryName.substringBeforeLast('.'), predicate, ClassHierarchySession())
    }

    private fun findClass(binaryName: String): PsiClass? = JavaPsiFacade.getInstance(project)
        .findClass(binaryName.replace('$', '.'), GlobalSearchScope.allScope(project))

    private fun addLibrary(classes: Map<String, ByteArray>) {
        val directory = FileUtil.createTempDirectory("archunitlens-target-facts", null, true).toPath()
        JarOutputStream(Files.newOutputStream(directory.resolve(LIBRARY_JAR))).use { output ->
            classes.forEach { (internalName, bytes) ->
                output.putNextEntry(JarEntry("$internalName.class"))
                output.write(bytes)
                output.closeEntry()
            }
        }
        VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        PsiTestUtil.addLibrary(testRootDisposable, module, "target-facts", directory.toString(), LIBRARY_JAR)
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }

    private companion object {
        const val LIBRARY_JAR = "target-facts.jar"

        /**
         * An abstract enum with constant bodies, an enum with a body that is not abstract, a final class, a member
         * interface, an annotation, a record, a `protected` inner class, a static nested enum and class, and an abstract
         * class.
         */
        val JDK_CLASSES = listOf(
            "java.util.Locale\$IsoCountryCode",
            "javax.lang.model.element.Modifier",
            "java.lang.String",
            "java.util.Map\$Entry",
            "java.lang.annotation.Retention",
            "jdk.net.UnixDomainPrincipal",
            "java.awt.Component\$AccessibleAWTComponent",
            "java.lang.Thread\$State",
            "java.util.AbstractMap\$SimpleEntry",
            "java.util.AbstractList",
        )

        val LIBRARY_CLASSES = listOf("lib.Mode", "lib.Outer", "lib.Outer\$Prot", "lib.Outer\$Bare", "lib.Marked", "lib.Rec", "lib.Impl", "lib.Meta", "lib.Synth", "lib.Orphan")

        /** The library, by internal name, as a JVM language compiler other than javac could write it. */
        fun libraryClasses(): Map<String, ByteArray> {
            val outerEntries: (ClassWriter) -> Unit = { writer ->
                writer.visitInnerClass("lib/Outer\$Prot", "lib/Outer", "Prot", Opcodes.ACC_PROTECTED or Opcodes.ACC_STATIC)
                writer.visitInnerClass("lib/Outer\$Bare", "lib/Outer", "Bare", Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT)
            }
            return mapOf(
                "lib/ClassRetained" to classFile("lib/ClassRetained", ANNOTATION, interfaces = arrayOf("java/lang/annotation/Annotation")),
                "lib/Meta" to classFile("lib/Meta", ANNOTATION, interfaces = arrayOf("java/lang/annotation/Annotation")) { it.retainAtRuntime() },
                "lib/Runtime" to classFile("lib/Runtime", ANNOTATION, interfaces = arrayOf("java/lang/annotation/Annotation")) {
                    it.retainAtRuntime()
                    it.visitAnnotation("Llib/Meta;", true).visitEnd()
                },
                "lib/Marked" to classFile("lib/Marked", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER) {
                    it.visitAnnotation("Llib/ClassRetained;", false).visitEnd()
                    it.visitAnnotation("Llib/Runtime;", true).visitEnd()
                },
                "lib/Mode" to classFile("lib/Mode", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER or Opcodes.ACC_ABSTRACT or Opcodes.ACC_ENUM, superName = "java/lang/Enum") {
                    it.visitField(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL or Opcodes.ACC_ENUM, "A", "Llib/Mode;", null, null).visitEnd()
                    it.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "run", "()V", null, null).visitEnd()
                },
                "lib/Outer" to classFile("lib/Outer", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, members = outerEntries),
                "lib/Outer\$Prot" to classFile("lib/Outer\$Prot", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, members = outerEntries),
                "lib/Outer\$Bare" to classFile("lib/Outer\$Bare", Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT, members = outerEntries),
                "lib/Rec" to classFile("lib/Rec", Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER or Opcodes.ACC_RECORD, superName = "java/lang/Record") {
                    it.visitRecordComponent("x", "I", null).visitEnd()
                    it.visitField(Opcodes.ACC_PRIVATE or Opcodes.ACC_FINAL, "x", "I", null, null).visitEnd()
                },
                "lib/Impl" to classFile("lib/Impl", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, superName = "java/util/AbstractList", interfaces = arrayOf("java/lang/Runnable")),
                "lib/Synth" to classFile("lib/Synth", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER or Opcodes.ACC_SYNTHETIC),
                "lib/Orphan" to classFile("lib/Orphan", Opcodes.ACC_PUBLIC or Opcodes.ACC_SUPER, superName = "gone/Base", interfaces = arrayOf("gone/Port")) {
                    it.visitAnnotation("Lgone/Mark;", true).visitEnd()
                },
            )
        }

        const val ANNOTATION = Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT or Opcodes.ACC_ANNOTATION

        fun classFile(
            internalName: String,
            access: Int,
            superName: String = "java/lang/Object",
            interfaces: Array<String>? = null,
            members: (ClassWriter) -> Unit = {},
        ): ByteArray {
            val writer = ClassWriter(0)
            writer.visit(Opcodes.V17, access, internalName, null, superName, interfaces)
            members(writer)
            writer.visitEnd()
            return writer.toByteArray()
        }

        fun ClassWriter.retainAtRuntime() {
            visitAnnotation("Ljava/lang/annotation/Retention;", true).apply {
                visitEnum("value", "Ljava/lang/annotation/RetentionPolicy;", "RUNTIME")
                visitEnd()
            }
        }

        /**
         * The predicates [convert] makes of a row whose arguments are [arguments], with arguments that the class of
         * [facts] matches and arguments that it does not.
         */
        fun samplePredicates(
            arguments: DslArguments<*>,
            facts: ArchUnitClassFile.Facts,
            convert: (DslArgumentReader) -> DslRead<PredicateExpr>,
        ): List<PredicateExpr> {
            val simpleName = facts.simpleName
            val samples: List<Any> = when (arguments) {
                DslArguments.None -> listOf(Unit)
                DslArguments.Text -> listOf(simpleName, simpleName.take(2), simpleName.takeLast(2), facts.name, "", "Absent", "$simpleName[]")
                DslArguments.RegularExpression -> listOf(".*${Regex.escape(simpleName)}", ".*\\..*", "absent\\..*")
                is DslArguments.TypeName -> when (arguments.lookup) {
                    TypeLookup.QUALIFIED_NAME -> facts.annotations + listOf("java.lang.Deprecated", "lib.ClassRetained", "lib.Meta")
                    TypeLookup.RESOLVED_CLASS -> listOfNotNull(facts.name, facts.superName) + facts.interfaces +
                        listOf("java.lang.Object", "java.lang.Enum", "java.lang.Record", "java.lang.Runnable", "java.util.List", "lib.Meta", "lib.Impl")
                    TypeLookup.RESOLVED_INTERFACE ->
                        facts.interfaces +
                            listOf("java.lang.Runnable", "java.io.Serializable", "java.lang.Comparable", "java.util.List", "java.lang.constant.Constable")
                }
                is DslArguments.PackageIdentifiers -> listOf(listOf(facts.packageName), listOf("..absent.."), listOf("java.."))
                DslArguments.JavaModifier -> ClassModifier.entries
                else -> error("no class predicate takes $arguments")
            }
            return samples.distinct().map { sample ->
                when (val read = convert(SampleReader(sample))) {
                    is DslRead.Value -> read.value
                    is DslRead.Rejected -> error("$sample was rejected: ${read.reason}")
                }
            }
        }

        /** The leaf with the opposite requirement; without an `else`, so that a new leaf has to say what its negation is. */
        private fun PredicateExpr.negated(): PredicateExpr = when (this) {
            is PredicateExpr.AreAnnotatedWith -> PredicateExpr.AreNotAnnotatedWith(qualifiedName)
            is PredicateExpr.AreNotAnnotatedWith -> PredicateExpr.AreAnnotatedWith(qualifiedName)
            is PredicateExpr.ResideInPackages -> PredicateExpr.ResideOutsideOfPackages(patterns)
            is PredicateExpr.ResideOutsideOfPackages -> PredicateExpr.ResideInPackages(patterns)
            is PredicateExpr.HaveSimpleNameEndingWith -> PredicateExpr.HaveSimpleNameNotEndingWith(suffix)
            is PredicateExpr.HaveSimpleNameNotEndingWith -> PredicateExpr.HaveSimpleNameEndingWith(suffix)
            is PredicateExpr.AreMetaAnnotatedWith -> copy(expected = !expected)
            is PredicateExpr.AreAssignableTo -> copy(expected = !expected)
            is PredicateExpr.Implement -> copy(expected = !expected)
            is PredicateExpr.AreAssignableFrom -> copy(expected = !expected)
            is PredicateExpr.AreAnnotations -> copy(expected = !expected)
            is PredicateExpr.HaveSimpleName -> copy(expected = !expected)
            is PredicateExpr.HaveSimpleNameStartingWith -> copy(expected = !expected)
            is PredicateExpr.HaveSimpleNameContaining -> copy(expected = !expected)
            is PredicateExpr.HaveFullyQualifiedName -> copy(expected = !expected)
            is PredicateExpr.HaveNameMatching -> copy(expected = !expected)
            is PredicateExpr.HavePosition -> copy(expected = !expected)
            is PredicateExpr.HaveVisibility -> copy(expected = !expected)
            is PredicateExpr.HaveModifier -> copy(expected = !expected)
            is PredicateExpr.AreInterfaces -> copy(expected = !expected)
            is PredicateExpr.AreEnums -> copy(expected = !expected)
            is PredicateExpr.AreRecords -> copy(expected = !expected)
            PredicateExpr.All, is PredicateExpr.Leaf, is PredicateExpr.And, is PredicateExpr.Or -> error("$this is no row of the class predicate table")
        }

        private fun PredicateExpr.readsOnlyNameOrPackage(): Boolean = this is PredicateExpr.ResideInPackages ||
            this is PredicateExpr.ResideOutsideOfPackages ||
            this is PredicateExpr.HaveSimpleNameEndingWith ||
            this is PredicateExpr.HaveSimpleNameNotEndingWith ||
            this is PredicateExpr.HaveSimpleName ||
            this is PredicateExpr.HaveSimpleNameStartingWith ||
            this is PredicateExpr.HaveSimpleNameContaining ||
            this is PredicateExpr.HaveFullyQualifiedName ||
            this is PredicateExpr.HaveNameMatching
    }

    /** Hands one [sample] to whichever argument kind the row reads. */
    private class SampleReader(private val sample: Any) : DslArgumentReader {
        @Suppress("UNCHECKED_CAST")
        private fun <V> value(): DslRead<V> = DslRead.Value(sample as V)

        override fun text(): DslRead<String> = value()

        override fun regex(): DslRead<String> = value()

        override fun typeName(lookup: TypeLookup): DslRead<String> = value()

        override fun packageIdentifiers(single: Boolean): DslRead<List<String>> = value()

        override fun javaModifier(): DslRead<ClassModifier> = value()

        override fun ownerAndName(): DslRead<CodeAccessTarget> = error("no class predicate reads an access target")

        override fun methodTarget(): DslRead<CodeAccessTarget> = error("no class predicate reads an access target")

        override fun constructorTarget(): DslRead<CodeAccessTarget> = error("no class predicate reads an access target")

        override fun parameterTypes(): DslRead<List<String>> = error("no class predicate reads parameter types")
    }
}

/**
 * What ArchUnit 1.4.1 imports from a class file, read with ASM as its `JavaClassProcessor` reads it: the class flags,
 * with `STATIC` and `FINAL` for a record, replaced for a member class by the flags of its own `InnerClasses` entry, which
 * also gives a nested class its simple name; both visible and invisible annotations; and no superclass for an interface.
 */
internal object ArchUnitClassFile {
    data class Facts(
        val name: String,
        val access: Int,
        val superName: String?,
        val interfaces: List<String>,
        val annotations: List<String>,
        val innerEntry: InnerEntry?,
    ) {
        val packageName: String get() = name.substringBeforeLast('.', "")

        val simpleName: String
            get() = if (innerEntry != null) innerEntry.innerName.orEmpty() else ensureSimpleName(name)

        val isInterface: Boolean get() = access and Opcodes.ACC_INTERFACE != 0
        val isMember: Boolean get() = innerEntry?.outerName != null
        val isNested: Boolean get() = innerEntry != null

        val modifiers: Set<ClassModifier>
            get() {
                val flags = if (isMember) checkNotNull(innerEntry).access else access
                val modifiers = MODIFIER_FLAGS.filterValues { flags and it != 0 }.keys.toMutableSet()
                if (!isMember && access and Opcodes.ACC_RECORD != 0) modifiers += listOf(ClassModifier.STATIC, ClassModifier.FINAL)
                return modifiers
            }

        companion object {
            /** A class known by its name only. */
            fun ofName(name: String) = Facts(name, 0, null, emptyList(), emptyList(), null)

            /** ArchUnit's `Formatters.ensureSimpleName`. */
            fun ensureSimpleName(name: String): String {
                val afterDot = name.substringAfterLast('.')
                val candidate = afterDot.substringAfterLast('$')
                val start = candidate.indexOfFirst { Character.isJavaIdentifierStart(it) }
                return if (start < 0) "" else candidate.substring(start)
            }
        }
    }

    data class InnerEntry(val outerName: String?, val innerName: String?, val access: Int)

    /** Reads the class files that [bytesOf] finds by internal name, and decides predicates on them. */
    class Reader(private val bytesOf: (String) -> ByteArray?) {
        private val cache = HashMap<String, Facts?>()

        fun facts(binaryName: String): Facts? = cache.getOrPut(binaryName) {
            bytesOf(binaryName.replace('.', '/'))?.let(::read)
        }

        /** ArchUnit's verdict, or `null` when it depends on what the rule imports besides the class or a class file is missing. */
        fun verdict(
            facts: Facts,
            predicate: PredicateExpr,
        ): Boolean? = when (predicate) {
            is PredicateExpr.AreAnnotatedWith -> predicate.qualifiedName in facts.annotations
            is PredicateExpr.AreNotAnnotatedWith -> predicate.qualifiedName !in facts.annotations
            is PredicateExpr.AreMetaAnnotatedWith -> metaAnnotated(facts, predicate.qualifiedName, HashSet())?.let { it == predicate.expected }
            is PredicateExpr.AreAssignableTo -> supertypes(facts)?.let { (predicate.qualifiedName in it) == predicate.expected }
            is PredicateExpr.Implement -> interfaces(facts)?.let { (!facts.isInterface && predicate.qualifiedName in it) == predicate.expected }
            is PredicateExpr.AreAssignableFrom -> when {
                predicate.qualifiedName == facts.name -> predicate.expected
                // A subclass counts only when the rule imports it, which this test does not model.
                else -> facts(predicate.qualifiedName)?.let(::supertypes)?.let { if (facts.name in it) null else !predicate.expected }
            }
            is PredicateExpr.AreAnnotations -> (facts.access and Opcodes.ACC_ANNOTATION != 0) == predicate.expected
            is PredicateExpr.ResideInPackages -> predicate.compiledPatterns.any { it.matches(facts.packageName) }
            is PredicateExpr.ResideOutsideOfPackages -> predicate.compiledPatterns.none { it.matches(facts.packageName) }
            is PredicateExpr.HaveSimpleNameEndingWith -> facts.simpleName.endsWith(predicate.suffix)
            is PredicateExpr.HaveSimpleNameNotEndingWith -> !facts.simpleName.endsWith(predicate.suffix)
            is PredicateExpr.HaveSimpleName -> (facts.simpleName == predicate.name) == predicate.expected
            is PredicateExpr.HaveSimpleNameStartingWith -> facts.simpleName.startsWith(predicate.prefix) == predicate.expected
            is PredicateExpr.HaveSimpleNameContaining -> facts.simpleName.contains(predicate.infix) == predicate.expected
            is PredicateExpr.HaveFullyQualifiedName -> (facts.name == predicate.name) == predicate.expected
            is PredicateExpr.HaveNameMatching -> Regex(predicate.pattern).matches(facts.name) == predicate.expected
            is PredicateExpr.HavePosition -> position(facts, predicate.position) == predicate.expected
            is PredicateExpr.HaveVisibility -> visibility(facts, predicate.visibility) == predicate.expected
            is PredicateExpr.HaveModifier -> (predicate.modifier in facts.modifiers) == predicate.expected
            is PredicateExpr.AreInterfaces -> facts.isInterface == predicate.expected
            is PredicateExpr.AreEnums -> (facts.access and Opcodes.ACC_ENUM != 0) == predicate.expected
            is PredicateExpr.AreRecords -> (facts.access and Opcodes.ACC_RECORD != 0) == predicate.expected
            PredicateExpr.All, is PredicateExpr.Leaf, is PredicateExpr.And, is PredicateExpr.Or -> null
        }

        private fun position(
            facts: Facts,
            position: ClassPosition,
        ): Boolean = when (position) {
            ClassPosition.TOP_LEVEL -> !facts.isNested
            ClassPosition.NESTED -> facts.isNested
            ClassPosition.MEMBER -> facts.isMember
            ClassPosition.INNER -> facts.isNested && ClassModifier.STATIC !in facts.modifiers
            ClassPosition.ANONYMOUS -> facts.isNested && facts.innerEntry?.innerName == null
            ClassPosition.LOCAL -> facts.isNested && !facts.isMember && facts.simpleName.isNotEmpty()
        }

        private fun visibility(
            facts: Facts,
            visibility: ClassVisibility,
        ): Boolean = when (visibility) {
            ClassVisibility.PUBLIC -> ClassModifier.PUBLIC in facts.modifiers
            ClassVisibility.PROTECTED -> ClassModifier.PROTECTED in facts.modifiers
            ClassVisibility.PRIVATE -> ClassModifier.PRIVATE in facts.modifiers
            ClassVisibility.PACKAGE_PRIVATE -> facts.modifiers.none { it in ACCESS_MODIFIERS }
        }

        /** The class, its superclasses, and all its interfaces, by name; `null` when a class file is missing. */
        private fun supertypes(facts: Facts): Set<String>? {
            val names = linkedSetOf(facts.name)
            var current = facts
            while (!current.isInterface) {
                val superName = current.superName ?: break
                names += superName
                current = facts(superName) ?: return null
            }
            return names + (interfaces(facts) ?: return null)
        }

        /** Every interface of the class and of its superclasses, transitively; `null` when a class file is missing. */
        private fun interfaces(facts: Facts): Set<String>? {
            val found = linkedSetOf<String>()
            val pending = ArrayDeque<Facts>().apply { add(facts) }
            while (pending.isNotEmpty()) {
                val next = pending.removeFirst()
                val parents = next.interfaces + listOfNotNull(next.superName.takeUnless { next.isInterface })
                parents.forEach { name ->
                    val parent = facts(name) ?: return null
                    if (parent.isInterface) found += name
                    pending += parent
                }
            }
            return found
        }

        private fun metaAnnotated(
            facts: Facts,
            qualifiedName: String,
            visited: MutableSet<String>,
        ): Boolean? {
            if (qualifiedName in facts.annotations) return true
            var unknown = false
            facts.annotations.filter(visited::add).forEach { annotation ->
                when (facts(annotation)?.let { metaAnnotated(it, qualifiedName, visited) }) {
                    true -> return true
                    null -> unknown = true
                    false -> Unit
                }
            }
            return if (unknown) null else false
        }

        private fun read(bytes: ByteArray): Facts {
            var facts: Facts? = null
            val annotations = mutableListOf<String>()
            var innerEntry: InnerEntry? = null
            ClassReader(bytes).accept(
                object : ClassVisitor(Opcodes.API_VERSION) {
                    override fun visit(
                        version: Int,
                        access: Int,
                        name: String,
                        signature: String?,
                        superName: String?,
                        interfaces: Array<out String>?,
                    ) {
                        facts = Facts(
                            name.replace('/', '.'),
                            access and Opcodes.ACC_DEPRECATED.inv(),
                            superName?.replace('/', '.'),
                            interfaces.orEmpty().map { it.replace('/', '.') },
                            emptyList(),
                            null,
                        )
                    }

                    override fun visitAnnotation(
                        descriptor: String,
                        visible: Boolean,
                    ): AnnotationVisitor? {
                        annotations += descriptor.removePrefix("L").removeSuffix(";").replace('/', '.')
                        return null
                    }

                    override fun visitInnerClass(
                        name: String,
                        outerName: String?,
                        innerName: String?,
                        access: Int,
                    ) {
                        if (name.replace('/', '.') == facts?.name) innerEntry = InnerEntry(outerName, innerName, access)
                    }
                },
                ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
            )
            return checkNotNull(facts).copy(annotations = annotations, innerEntry = innerEntry)
        }
    }

    private val ACCESS_MODIFIERS = setOf(ClassModifier.PUBLIC, ClassModifier.PROTECTED, ClassModifier.PRIVATE)

    private val MODIFIER_FLAGS = mapOf(
        ClassModifier.PUBLIC to Opcodes.ACC_PUBLIC,
        ClassModifier.PROTECTED to Opcodes.ACC_PROTECTED,
        ClassModifier.PRIVATE to Opcodes.ACC_PRIVATE,
        ClassModifier.STATIC to Opcodes.ACC_STATIC,
        ClassModifier.FINAL to Opcodes.ACC_FINAL,
        ClassModifier.ABSTRACT to Opcodes.ACC_ABSTRACT,
        ClassModifier.SYNTHETIC to Opcodes.ACC_SYNTHETIC,
    )
}
