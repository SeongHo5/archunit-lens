package io.github.archunitlens.inspections

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.SymbolicAccessOwner
import io.github.archunitlens.rules.evaluator.SymbolicOwner
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/** Issue #136: exact access owners follow the symbolic owner javac records, which ArchUnit compares with the rule owner. */
class SymbolicAccessOwnerInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf("Base", "Sub", "Plain", "Overriding", "Hidden", "Exposed", "Holder").forEach { name ->
            myFixture.addFileToProject("com/example/owners/$name.java", testData("$name.java"))
        }
        exampleSources.forEach { name -> myFixture.addFileToProject("com/example/$name.java", testData("$name.java")) }
    }

    fun testObjectMethodsRecordObjectForClassReceiversAndUnqualifiedCalls() {
        assertEquals(
            listOf(
                "wait();" to "object_wait",
                "this.notify();" to "object_notify",
                "plain.hashCode();" to "object_hashCode",
                "overriding.hashCode();" to "overriding_hashCode",
                // Interface receivers keep the javac 18+ owner until the compiler version is known (#142).
                "task.hashCode();" to "runnable_hashCode",
                "super.hashCode();" to "object_hashCode",
                "plains.hashCode();" to "object_hashCode",
                "hashCode();" to "object_hashCode",
                // An interface body records the interface itself, as javac 18+ does (#142).
                "return hashCode();" to "defaults_hashCode",
                "return this.hashCode();" to "defaults_hashCode",
            ),
            warningsIn("ObjectMethodCalls"),
        )
    }

    fun testUnqualifiedStaticMembersThroughEnclosingClassRecordDeclaringClass() {
        assertEquals(
            listOf(
                "sm();" to "outer_sm",
                "SF = 1;" to "outer_SF",
                "im();" to "outer_im",
                "Runnable deferred = () -> sm();" to "outer_sm",
                "new Thread(Integer.toString(SF)) {};" to "outer_SF",
                "sm();" to "base_sm",
                "SF = 2;" to "base_SF",
                "im();" to "outer_im",
                "sm();" to "base_sm",
            ),
            warningsIn("StaticOuter"),
        )
    }

    fun testStaticImportsRecordImportedType() {
        assertEquals(
            listOf(
                "sm();" to "sub_sm",
                "SF = 3;" to "sub_SF",
                "com.example.owners.Sub.sm();" to "sub_sm",
                "com.example.owners.Base.sm();" to "base_sm",
            ),
            warningsIn("StaticImportCalls"),
        )
        assertEquals(
            listOf("sm();" to "sub_sm", "SF = 4;" to "sub_SF"),
            warningsIn("StaticImportOnDemandCalls"),
        )
    }

    fun testStaticTypeQualifiersResolveThroughOnDemandImportsAndNestedClasses() {
        assertEquals(
            listOf(
                "Sub.sm();" to "sub_sm",
                "Holder.Nested.nm();" to "holder_nested_nm",
            ),
            warningsIn("QualifiedStaticCalls"),
        )
    }

    fun testAnonymousAndLocalReceiversStayUnknownExceptObjectMembers() {
        assertEquals(
            listOf(
                "new Base() {}.hashCode();" to "object_hashCode",
                "thread.start();" to "thread_start",
                "base.im();" to "base_im",
            ),
            warningsIn("AnonymousReceivers"),
        )
    }

    fun testEnumConstantBodiesStayUnknown() {
        assertEquals(listOf("PLUS.describe();" to "operation_describe"), warningsIn("Operation"))
    }

    fun testMethodReferencesArraysAndConstructorReferencesExposeJavacOwners() {
        val file = myFixture.addFileToProject("com/example/MethodReferences.java", testData("MethodReferences.java"))
        val references = PsiTreeUtil.findChildrenOfType(file, PsiMethodReferenceExpression::class.java)
            .map { reference -> reference.text to SymbolicAccessOwner.of(reference, reference.resolve() as? PsiMember) }
        val string = "java.lang.String"
        assertEquals(
            listOf(
                "Sub::sm" to SymbolicOwner.Type("com.example.owners.Base"),
                "Sub::im" to SymbolicOwner.Type("com.example.owners.Base"),
                "sub::im" to SymbolicOwner.Type("com.example.owners.Base"),
                "Sub::hashCode" to SymbolicOwner.Type("java.lang.Object"),
                "super::im" to SymbolicOwner.Type("com.example.owners.Base"),
                "names::clone" to SymbolicOwner.Array(string, 1, primitiveElement = false),
                "numbers::clone" to SymbolicOwner.Array("int", 1, primitiveElement = true),
                "Sub::vm" to SymbolicOwner.Type("com.example.owners.Sub"),
                "Sub::vm" to SymbolicOwner.Type("com.example.owners.Base"),
                "Exposed::hm" to SymbolicOwner.Type("com.example.owners.Exposed"),
                "Sub::new" to SymbolicOwner.Type("com.example.owners.Sub"),
                "String[]::new" to SymbolicOwner.Array(string, 1, primitiveElement = false),
                "Local::new" to SymbolicOwner.Unnamed(PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java).single { it.name == "Local" }),
            ),
            references,
        )
        val arrayLength = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).single { it.text == "names.length" }
        assertEquals(SymbolicOwner.Array(string, 1, primitiveElement = false), SymbolicAccessOwner.of(arrayLength, arrayLength.resolve() as? PsiMember))
        assertEquals(
            listOf(SymbolicOwner.Array(string, 1, primitiveElement = false), SymbolicOwner.Type("java.lang.Object")),
            PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java)
                .map { call -> SymbolicAccessOwner.of(call.methodExpression, call.resolveMethod()) },
        )
    }

    fun testIntersectionReceiversRecordTheDeclaringClassUnlessTheFirstBoundIsASubtype() {
        val file = myFixture.addFileToProject("com/example/IntersectionReceivers.java", testData("IntersectionReceivers.java"))
        val port = SymbolicOwner.Type("com.example.IntersectionReceivers\$Port")
        val calls = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java)
            .filter { it.methodExpression.referenceName == "ping" }
            .map { call -> call.text to SymbolicAccessOwner.of(call.methodExpression, call.resolveMethod()) }
        assertEquals(
            listOf(
                "value.ping()" to port,
                "value.ping()" to port,
                "value.ping()" to SymbolicOwner.Type("com.example.IntersectionReceivers\$PortBase"),
                "value.ping()" to port,
            ),
            calls,
        )
        val field = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).single { it.text == "value.NAMES" }
        assertEquals(port, SymbolicAccessOwner.of(field, field.resolve() as? PsiMember))
    }

    fun testCapturedWildcardReceiversRecordTheBoundJavacErasesTo() {
        val file = myFixture.addFileToProject("com/example/CapturedReceivers.java", testData("CapturedReceivers.java"))
        fun owner(name: String) = SymbolicOwner.Type("com.example.CapturedReceivers\$$name")
        val accesses = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java)
            .filter { it.qualifierExpression?.text == "box.get()" }
            .map { reference ->
                val method = PsiTreeUtil.getParentOfType(reference, PsiMethod::class.java)?.name
                "$method: ${reference.referenceName}" to SymbolicAccessOwner.of(reference, reference.resolve() as? PsiMember)
            }
        assertEquals(
            listOf(
                "classFromTypeParameter: run" to owner("RootBase"),
                "classFromTypeParameter: count" to owner("RootBase"),
                "classFromWildcard: run" to owner("RootBase"),
                "interfacesWithLongerPathFromTypeParameter: call" to owner("SubApi"),
                "interfacesWithLongerPathFromWildcard: call" to owner("SubApi"),
                "firstBoundWithoutTheMember: call" to owner("Api"),
                "interfacesOnPathsOfTheSameLength: call" to SymbolicOwner.OneOf(setOf(owner("Api"), owner("SubApi"))),
                "neitherTiedInterfaceHasTheMember: lone" to owner("Lone"),
            ),
            accesses,
        )
    }

    /**
     * javac keeps the written order of a cast, also of a bound that another bound extends, and the declared order of a
     * captured `?`, `? super`, or `? extends` whose declared bound is a subtype of the wildcard bound, and orders the
     * bounds of a type variable that only its bounds constrain by `glb`. An intersection inferred from an argument, for
     * a lambda parameter, or for a `var` may erase to any of its bounds, written ones included, so each of them is a
     * candidate for its owner; so may an array element or an assignment that such a type reaches, and the parameter of a
     * lambda that another lambda returns. The parameter of a lambda in the result of a switch expression is unknown in
     * such a file even with a written target type. A variable with a written type keeps that type, as does the
     * parameter of a lambda that a method returns. A method reference that javac compiles into a lambda, such as one
     * with varargs, follows the same rule, and an unbound one whose context such a cast reaches has no owner; a plain
     * one names the declaring class. An array that such a cast may reach erases to an array of any of the bounds, so
     * the owner of its `clone()` is unknown.
     */
    fun testIntersectionReceiversFollowTheOrderOfTheirSource() {
        val file = myFixture.addFileToProject("com/example/IntersectionSources.java", testData("IntersectionSources.java"))
        fun owner(name: String) = SymbolicOwner.Type("com.example.IntersectionSources\$$name")
        val apiOrSubApi = SymbolicOwner.OneOf(setOf(owner("Api"), owner("SubApi")))
        val calls = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java)
            .filter { it.methodExpression.referenceName == "call" }
            .map { call -> PsiTreeUtil.getParentOfType(call, PsiMethod::class.java)?.name to SymbolicAccessOwner.of(call.methodExpression, call.resolveMethod()) }
        assertEquals(
            listOf(
                "cast" to owner("Api"),
                "castSubApiFirst" to owner("SubApi"),
                "castClassFirst" to owner("Api"),
                "castThree" to owner("Api"),
                "castThroughVar" to apiOrSubApi,
                "unbounded" to owner("Api"),
                "lowerBounded" to owner("Api"),
                "declaredBelowWildcard" to owner("Api"),
                "declaredBelowWildcardSecond" to owner("SubApi"),
                "wildcardBelowDeclared" to owner("Both"),
                "threeDeclared" to owner("Api"),
                "inferredInterfaces" to owner("SubApi"),
                "declaredBelowOneWildcard" to owner("SubApi"),
                "explicitTypeArgument" to owner("Both"),
                "inferredFromArgument" to apiOrSubApi,
                "inferredThroughOptional" to apiOrSubApi,
                "inferredThroughDiamond" to apiOrSubApi,
                "lambdaParameter" to apiOrSubApi,
                "redundantCast" to owner("Api"),
                "redundantCastSubApiFirst" to owner("SubApi"),
                "redundantInferred" to apiOrSubApi,
                "redundantThroughVar" to apiOrSubApi,
                "arrayElement" to apiOrSubApi,
                "assignment" to apiOrSubApi,
                "arrayField" to apiOrSubApi,
                "declaredVariable" to owner("SubApi"),
                "lambdaArgument" to apiOrSubApi,
                "lambdaReturnedByLambda" to apiOrSubApi,
                "lambdaReturnedByMethod" to owner("SubApi"),
                "lambdaOfSwitchRule" to SymbolicOwner.Unknown,
                "lambdaYielded" to SymbolicOwner.Unknown,
                "lambdaOfSwitchRuleWithDeclaredType" to SymbolicOwner.Unknown,
            ),
            calls,
        )
        val references = PsiTreeUtil.findChildrenOfType(file, PsiMethodReferenceExpression::class.java).map { reference ->
            PsiTreeUtil.getParentOfType(reference, PsiMethod::class.java)?.name to SymbolicAccessOwner.of(reference, reference.resolve() as? PsiMember)
        }
        assertEquals(
            listOf(
                "varargsReference" to apiOrSubApi,
                "plainReference" to owner("Api"),
                "arrayCloneReference" to SymbolicOwner.Unknown,
                "unboundVarargsReference" to SymbolicOwner.Unknown,
                "unboundVarargsReferenceOfOneBound" to owner("SubApi"),
            ),
            references,
        )
        val clones = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java)
            .filter { it.methodExpression.referenceName == "clone" }
            .map { call -> PsiTreeUtil.getParentOfType(call, PsiMethod::class.java)?.name to SymbolicAccessOwner.of(call.methodExpression, call.resolveMethod()) }
        val subApiArray = SymbolicOwner.Array("com.example.IntersectionSources\$SubApi", 1, primitiveElement = false)
        assertEquals(listOf("arrayClone" to SymbolicOwner.Unknown, "arrayCloneOfOneBound" to subApiArray), clones)
    }

    private fun warningsIn(className: String): List<Pair<String, String>> {
        myFixture.configureFromTempProjectFile("com/example/$className.java")
        val document = myFixture.editor.document
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .sortedWith(compareBy({ it.second.startOffset }, { it.second.description }))
            .map { (rule, warning) ->
                val line = document.getLineNumber(warning.startOffset)
                val lineText = document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
                lineText.trim() to rule
            }
    }

    private fun testData(name: String): String = Path
        .of("src/test/testData/codeAccess/symbolicOwners", name)
        .toFile()
        .readText()
}

private val exampleSources = listOf(
    "ArchitectureRules",
    "ObjectMethodCalls",
    "StaticOuter",
    "StaticImportCalls",
    "StaticImportOnDemandCalls",
    "QualifiedStaticCalls",
    "AnonymousReceivers",
    "Operation",
)
