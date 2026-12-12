package io.github.archunitlens.inspections

import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ImplicitMembers
import java.nio.file.Path

/**
 * Issue #138: ArchUnit evaluates mandated members that have no source declaration, anonymous classes, and the
 * `package-info` class of an annotated package, so Lens evaluates them too.
 */
class ImplicitMemberInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = implicitMemberJdkDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        implicitMemberSources.forEach { (path, name) -> myFixture.addFileToProject(path, testData(name)) }
    }

    fun testEnumValuesAndValueOfAreEvaluatedWithoutSyntheticMembers() {
        assertEquals(
            sorted(
                Triple("Kind", "methods_are_not_public", "values()"),
                Triple("Kind", "methods_are_not_public", "valueOf(String)"),
                Triple("Kind", "methods_are_not_static", "values()"),
                Triple("Kind", "methods_are_not_static", "valueOf(String)"),
                Triple("A", "fields_are_not_final", null),
                Triple("B", "fields_are_not_final", null),
            ),
            warnings("com/example/mem/Kind.java"),
        )
    }

    fun testRecordCanonicalConstructorAccessorsFieldsAndObjectMethodsAreEvaluated() {
        assertEquals(
            sorted(
                Triple("(int x, int y)", "constructors_are_private", "Point(int, int)"),
                Triple("(int x, int y)", "methods_are_not_public", "equals(Object)"),
                Triple("(int x, int y)", "methods_are_not_public", "hashCode()"),
                Triple("(int x, int y)", "methods_are_not_public", "toString()"),
                Triple("(int x, int y)", "methods_are_not_final", "equals(Object)"),
                Triple("(int x, int y)", "methods_are_not_final", "hashCode()"),
                Triple("(int x, int y)", "methods_are_not_final", "toString()"),
                Triple("x", "methods_are_not_public", "x()"),
                Triple("x", "fields_are_not_final", "x"),
                Triple("y", "methods_are_not_public", "y()"),
                Triple("y", "fields_are_not_final", "y"),
            ),
            warnings("com/example/mem/Point.java"),
        )
    }

    fun testExplicitRecordDeclarationsReplaceTheirImplicitMembers() {
        assertEquals(
            sorted(
                Triple("Explicit", "constructors_are_private", null),
                Triple("x", "methods_are_not_public", null),
                Triple("x", "methods_are_not_final", null),
                Triple("x", "fields_are_not_final", "x"),
                Triple("toString", "methods_are_not_public", null),
                Triple("(int x)", "methods_are_not_public", "equals(Object)"),
                Triple("(int x)", "methods_are_not_public", "hashCode()"),
                Triple("(int x)", "methods_are_not_final", "equals(Object)"),
                Triple("(int x)", "methods_are_not_final", "hashCode()"),
            ),
            warnings("com/example/mem/Explicit.java"),
        )
    }

    fun testDefaultConstructorsAreEvaluatedAndLambdaMethodsAreNot() {
        assertEquals(
            sorted(
                Triple("WithLambda", "constructors_are_private", "WithLambda()"),
                Triple("InnerOne", "constructors_are_private", "InnerOne()"),
                Triple("task", "fields_are_not_final", null),
            ),
            warnings("com/example/mem/WithLambda.java"),
        )
    }

    fun testAnonymousClassesAreClassRuleTargetsWithoutRenameFixes() {
        assertEquals(
            sorted(
                Triple("Runnable", "services_end_with_Service", null),
                Triple("Runnable", "services_are_marked", null),
                Triple("{", "services_end_with_Service", null),
                Triple("{", "services_are_marked", null),
            ),
            warnings("com/example/service/OrderService.java"),
        )
        val anonymousWarning = myFixture.doHighlighting().first { myFixture.file.text.substring(it.startOffset, it.endOffset) == "Runnable" }
        assertTrue(
            anonymousWarning.description.orEmpty().contains(
                ArchUnitLensBundle.message("inspection.problem.target.anonymousClass", "Runnable", "com.example.service.OrderService"),
            ),
        )
        val enumConstantBodyWarning = myFixture.doHighlighting().first { myFixture.file.text.substring(it.startOffset, it.endOffset) == "{" }
        assertTrue(
            enumConstantBodyWarning.description.orEmpty().contains(
                ArchUnitLensBundle.message("inspection.problem.target.anonymousClass", "ModeService", "com.example.service.OrderService\$ModeService"),
            ),
        )
        myFixture.editor.caretModel.moveToOffset(anonymousWarning.startOffset)
        val appendSuffix = ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Service")
        assertFalse(myFixture.availableIntentions.any { it.text == appendSuffix })
    }

    fun testAnnotatedPackageInfoIsAClassRuleTargetAndUnannotatedPackageInfoIsNot() {
        val packageInfoWarnings = warningHighlights("com/example/service/package-info.java")
        assertEquals(listOf("services_end_with_Service"), packageInfoWarnings.map { it.second })
        val statement = checkNotNull((myFixture.file as PsiJavaFile).packageStatement)
        assertEquals(statement.packageReference.textRange.startOffset, packageInfoWarnings.single().first)
        assertTrue(
            myFixture.doHighlighting().single { it.description?.startsWith(rulePrefix) == true }.description.orEmpty()
                .contains(ArchUnitLensBundle.message("inspection.problem.target.packageInfo", "com.example.service")),
        )

        assertEmpty(warningHighlights("com/example/plain/package-info.java"))
    }

    fun testPackageInfoClassKindFactsDecideClassConventionRules() {
        assertEquals(
            sorted(
                Triple("com.example.pkg", "pkg_not_interfaces", null),
                Triple("com.example.pkg", "pkg_enums", null),
                Triple("com.example.pkg", "pkg_final", null),
                Triple("com.example.pkg", "pkg_interfaces_end_with_Service", null),
            ),
            warnings("com/example/pkg/package-info.java"),
        )
        assertEquals(
            sorted(
                Triple("PkgService", "pkg_interfaces", null),
                Triple("PkgService", "pkg_enums", null),
            ),
            warnings("com/example/pkg/PkgService.java"),
        )
    }

    fun testAnonymousClassEnumAndFinalFactsFollowTheClassFile() {
        assertEquals(
            sorted(
                Triple("Holder", "anon_are_final", null),
                Triple("Runnable", "anon_are_final", null),
                Triple("Runnable", "anon_non_enums_end_with_Holder", null),
                Triple("Mode", "anon_are_not_enums", null),
                Triple("Mode", "anon_are_final", null),
                Triple("{", "anon_are_not_enums", null),
                Triple("{", "anon_are_not_final", null),
                Triple("{", "anon_enums_end_with_Mode", null),
            ),
            warnings("com/example/anon/Holder.java"),
        )
    }

    fun testMandatedMemberFormsFollowTheKindAccessAndExplicitDeclarationsOfEachType() {
        assertEquals(
            sorted(
                Triple("Shapes", "constructors_are_private", "Shapes()"),
                Triple("h", "methods_are_not_public", "h()"),
                Triple("h", "fields_are_not_final", "h"),
                *objectMethodWarnings("(int h)", "equals(Object)", "hashCode()", "toString()"),
                Triple("(int s)", "constructors_are_private", "Shared(int)"),
                Triple("s", "methods_are_not_public", "s()"),
                Triple("s", "fields_are_not_final", "s"),
                Triple("equals", "methods_are_not_public", null),
                *objectMethodWarnings("(int s)", "hashCode()", "toString()"),
                *enumMethodWarnings("Level"),
                Triple("LOW", "fields_are_not_final", null),
                Triple("(int p)", "constructors_are_private", "LocalPoint(int)"),
                Triple("p", "methods_are_not_public", "p()"),
                Triple("p", "fields_are_not_final", "p"),
                *objectMethodWarnings("(int p)", "equals(Object)", "hashCode()", "toString()"),
                *enumMethodWarnings("LocalKind"),
                Triple("ONE", "fields_are_not_final", null),
            ),
            warnings("com/example/mem/Shapes.java"),
        )

        val types = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiClass::class.java).associateBy { it.name }
        fun implicitSignatures(name: String) = ImplicitMembers.of(checkNotNull(types[name]) { name }).map { it.signature }
        assertEquals(listOf("Shapes()"), implicitSignatures("Shapes"))
        assertEmpty(implicitSignatures("Api"))
        assertEmpty(implicitSignatures("Tag"))
        assertEquals(listOf("values()", "valueOf(String)"), implicitSignatures("Level"))
        assertEquals(listOf("LocalKind()", "values()", "valueOf(String)"), implicitSignatures("LocalKind"))
        assertEquals(listOf("Shared(int)", "s", "s()", "hashCode()", "toString()"), implicitSignatures("Shared"))
    }

    private fun warnings(path: String): List<Triple<String, String, String?>> {
        myFixture.configureFromTempProjectFile(path)
        val targetPattern = Regex(
            Regex.escape(ArchUnitLensBundle.message("inspection.problem.target.implicitMember", "\u0000")).replace("\u0000", "\\E(.+)\\Q"),
        )
        return myFixture.doHighlighting()
            .filter { it.description?.startsWith(rulePrefix) == true }
            .map { warning ->
                val lines = warning.description.orEmpty().lines()
                Triple(
                    myFixture.file.text.substring(warning.startOffset, warning.endOffset),
                    lines.first().removePrefix(rulePrefix),
                    lines.firstNotNullOfOrNull { targetPattern.matchEntire(it)?.groupValues?.get(1) },
                )
            }
            .let(::sorted)
    }

    private fun warningHighlights(path: String): List<Pair<Int, String>> {
        myFixture.configureFromTempProjectFile(path)
        return myFixture.doHighlighting()
            .filter { it.description?.startsWith(rulePrefix) == true }
            .map { it.startOffset to it.description.orEmpty().lines().first().removePrefix(rulePrefix) }
    }

    private fun objectMethodWarnings(anchor: String, vararg signatures: String): Array<Triple<String, String, String?>> = signatures
        .flatMap { signature ->
            listOf(Triple(anchor, "methods_are_not_public", signature), Triple(anchor, "methods_are_not_final", signature))
        }
        .toTypedArray()

    private fun enumMethodWarnings(anchor: String): Array<Triple<String, String, String?>> = listOf("values()", "valueOf(String)")
        .flatMap { signature ->
            listOf(Triple(anchor, "methods_are_not_public", signature), Triple(anchor, "methods_are_not_static", signature))
        }
        .toTypedArray()

    private val rulePrefix: String
        get() = ArchUnitLensBundle.message("inspection.problem.message", "")

    private fun sorted(vararg triples: Triple<String, String, String?>): List<Triple<String, String, String?>> = sorted(triples.toList())

    private fun sorted(triples: List<Triple<String, String, String?>>): List<Triple<String, String, String?>> = triples.sortedWith(compareBy({ it.first }, { it.second }, { it.third }))

    private fun testData(name: String): String = Path
        .of("src/test/testData/implicitMembers", name)
        .toFile()
        .readText()
}

private val implicitMemberSources = listOf(
    "com/example/ArchitectureRules.java" to "ArchitectureRules.java",
    "com/example/mem/Kind.java" to "Kind.java",
    "com/example/mem/Point.java" to "Point.java",
    "com/example/mem/Explicit.java" to "Explicit.java",
    "com/example/mem/WithLambda.java" to "WithLambda.java",
    "com/example/service/Marker.java" to "Marker.java",
    "com/example/service/OrderService.java" to "OrderService.java",
    "com/example/service/package-info.java" to "service-package-info.java",
    "com/example/plain/package-info.java" to "plain-package-info.java",
    "com/example/anon/Holder.java" to "Holder.java",
    "com/example/mem/Shapes.java" to "Shapes.java",
    "com/example/pkg/package-info.java" to "pkg-package-info.java",
    "com/example/pkg/PkgService.java" to "PkgService.java",
    "com/tngtech/archunit/core/domain/JavaModifier.java" to "JavaModifier.java",
)

private val implicitMemberJdkDescriptor = object : LightProjectDescriptor() {
    override fun getSdk(): Sdk = JavaSdk.getInstance().createJdk("Implicit member JDK", System.getProperty("java.home"), false)
}
