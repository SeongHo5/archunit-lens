package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.util.ClassUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Warnings of the class predicate and condition leaves. Each no-warning assertion has a positive control: a warning of
 * the same rule in the same file.
 */
class ClassLeafInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addJdkStubs("java.lang.Object", "java.lang.Override", "java.lang.Runnable")
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    /**
     * An anonymous class has the empty simple name. A top-level class whose name holds `$` gets no warning: ArchUnit cuts
     * its simple name at the last `$` of the binary name, which the declaration does not determine.
     */
    fun testSimpleNameLeaves() {
        addRules("simpleNameRules.java", supported = 3)
        assertEquals(
            setOf(
                "names_start_with_Order: com.example.names.OrderService\$1",
                "names_start_with_Order: com.example.names.OrderService\$Helper",
                "names_start_with_Order: com.example.names.OrderService\$Servlet",
                "names_are_not_Helper: com.example.names.OrderService\$Helper",
                "servlets_contain_Service: com.example.names.OrderService\$Servlet",
            ),
            warnings("OrderService.java"),
        )
        assertEquals(
            setOf(
                "names_start_with_Order: com.example.names.Order\$Legacy\$Helper",
                "names_are_not_Helper: com.example.names.Order\$Legacy\$Helper",
            ),
            warnings("Order\$Legacy.java"),
        )
    }

    /**
     * The fully qualified name is the JVM binary name. That of a local or anonymous class, and of a class declared inside one,
     * contains a number that javac assigns. No number makes one a chain of members or the member class of a rule, so these
     * classes warn as in the `fullName/binaryNames` oracle scenario.
     */
    fun testFullNameLeaves() {
        addRules("fullNameRules.java", supported = 3)
        assertEquals(
            setOf(
                "names_are_member_chains: com.example.fullname.Shipment\$lower",
                "names_are_member_chains: com.example.fullname.Shipment\$1",
                "names_are_member_chains: com.example.fullname.Shipment\$1Item",
                "names_are_member_chains: com.example.fullname.Shipment\$1Item\$part",
                "Item_is_the_member_of_Shipment: com.example.fullname.Shipment\$Api\$Item",
                "Item_is_the_member_of_Shipment: com.example.fullname.Shipment\$1Item",
                "nested_classes_are_not_Shipment_Item: com.example.fullname.Shipment\$Item",
            ),
            warnings("Shipment.java"),
        )
    }

    /**
     * Nested classes are member, local, or anonymous classes. A nested class is inner unless javac marks it static: local
     * enums and interfaces are inner, local records and the members of an interface are not.
     */
    fun testDeclarationPositionLeaves() {
        addRules("positionRules.java", supported = 3)
        assertEquals(
            setOf(
                "nested_classes_are_member_classes: com.example.position.Shapes\$1",
                "nested_classes_are_member_classes: com.example.position.Shapes\$2",
                "nested_classes_are_member_classes: com.example.position.Shapes\$1LocalClass",
                "nested_classes_are_member_classes: com.example.position.Shapes\$1LocalRecord",
                "nested_classes_are_member_classes: com.example.position.Shapes\$1LocalEnum",
                "nested_classes_are_member_classes: com.example.position.Shapes\$1LocalInterface",
                "classes_are_not_inner: com.example.position.Shapes\$Inner",
                "classes_are_not_inner: com.example.position.Shapes\$1",
                "classes_are_not_inner: com.example.position.Shapes\$2",
                "classes_are_not_inner: com.example.position.Shapes\$1LocalClass",
                "classes_are_not_inner: com.example.position.Shapes\$1LocalEnum",
                "classes_are_not_inner: com.example.position.Shapes\$1LocalInterface",
                "named_classes_are_top_level: com.example.position.Shapes\$StaticNested",
                "named_classes_are_top_level: com.example.position.Shapes\$Inner",
                "named_classes_are_top_level: com.example.position.Shapes\$Api",
                "named_classes_are_top_level: com.example.position.Shapes\$Api\$InInterface",
                "named_classes_are_top_level: com.example.position.Shapes\$Mode",
                "named_classes_are_top_level: com.example.position.Shapes\$Point",
                "named_classes_are_top_level: com.example.position.Shapes\$1LocalClass",
                "named_classes_are_top_level: com.example.position.Shapes\$1LocalRecord",
                "named_classes_are_top_level: com.example.position.Shapes\$1LocalEnum",
                "named_classes_are_top_level: com.example.position.Shapes\$1LocalInterface",
            ),
            warnings("Shapes.java"),
        )
    }

    /**
     * Member classes keep their declared access, and members of interfaces are public and static. Anonymous and local
     * classes have no access modifier. An enum with constant bodies that implements an interface and declares no abstract
     * method may or may not be abstract, so it gets no warning from the abstract selector.
     */
    fun testVisibilityAndModifierLeaves() {
        addRules("modifierRules.java", supported = 3)
        assertEquals(
            setOf(
                "nested_classes_are_private: com.example.access.Access\$ProtectedStatic",
                "nested_classes_are_private: com.example.access.Access\$Port",
                "nested_classes_are_private: com.example.access.Access\$Port\$InPort",
                "nested_classes_are_private: com.example.access.Access\$Kind",
                "nested_classes_are_private: com.example.access.Access\$Plugged",
                "nested_classes_are_private: com.example.access.Access\$Plugged\$1",
                "nested_classes_are_private: com.example.access.Access\$Point",
                "nested_classes_are_private: com.example.access.Access\$1",
                "nested_classes_are_private: com.example.access.Access\$1Local",
                "static_classes_are_final: com.example.access.Access\$ProtectedStatic",
                "static_classes_are_final: com.example.access.Access\$Port",
                "static_classes_are_final: com.example.access.Access\$Port\$InPort",
                "static_classes_are_final: com.example.access.Access\$Plugged",
                "abstract_classes_are_public: com.example.access.Access\$Port",
            ),
            warnings("Access.java"),
        )
    }

    /**
     * `areAssignableFrom(X)` holds for X and its supertypes, but ArchUnit finds X only among the imported classes, so a
     * supertype is unknown when the rule's `@AnalyzeClasses` scope does not cover X. `implement` holds for classes only. A
     * class whose superclass does not resolve gets no warning from a negated inheritance leaf.
     */
    fun testTypeKindAndInheritanceLeaves() {
        val files = listOf("Api.java", "Base.java", "Inherit.java", "Extension.java").associateWith(::addSource)
        addRules("inheritanceRules.java", supported = 7)
        assertEquals(
            setOf(
                "non_implementations_are_not_Api: com.example.inherit.Api",
            ),
            warningsIn(files.getValue("Api.java")),
        )
        assertEquals(
            setOf(
                "supertypes_of_Child_are_interfaces: com.example.inherit.Base",
                "supertypes_of_Extension_are_interfaces: com.example.inherit.Base",
                "scoped_supertypes_of_Child_are_interfaces: com.example.inherit.Base",
            ),
            warningsIn(files.getValue("Base.java")),
        )
        assertEquals(
            setOf(
                "supertypes_of_Child_are_interfaces: com.example.inherit.Child",
                "scoped_supertypes_of_Child_are_interfaces: com.example.inherit.Child",
                "non_implementations_are_not_Api: com.example.inherit.SubApi",
                "classes_implement_Api: com.example.inherit.Inherit",
                "classes_implement_Api: com.example.inherit.Unrelated",
                "annotations_are_named_Marker: com.example.inherit.Tag",
            ),
            warningsIn(files.getValue("Inherit.java")),
        )
    }

    /**
     * The supertype of an anonymous class is its base type. When that type or one of its supertypes does not resolve, the
     * class gets no warning from an inheritance condition; a resolvable anonymous class that violates still warns.
     */
    fun testAnonymousClassesWithAnUnprovableBaseTypeGetNoInheritanceWarning() {
        addSource("Port.java")
        addRules("anonymousHierarchyRules.java", supported = 2)
        assertEquals(
            setOf(
                "anonymous_classes_implement_Port: com.example.anon.Anonymous\$1",
                "anonymous_classes_are_Ports: com.example.anon.Anonymous\$1",
            ),
            warnings("Anonymous.java"),
        )
    }

    /**
     * A class is assignable from its own name even when another source root declares a class with the same binary name,
     * which the lookup of the name may return instead.
     */
    fun testClassIsAssignableFromItsOwnNameWhenTheNameIsDeclaredTwice() {
        val same = "package com.example.dup; public class Same {}"
        val first = myFixture.addFileToProject("first/com/example/dup/Same.java", same).virtualFile
        val second = myFixture.addFileToProject("second/com/example/dup/Same.java", same).virtualFile
        val other = myFixture.addFileToProject("first/com/example/dup/Other.java", "package com.example.dup; public class Other {}")
        addRules("duplicateNameRules.java", supported = 1)
        assertEquals(emptySet<String>(), warningsIn(first))
        assertEquals(emptySet<String>(), warningsIn(second))
        assertEquals(setOf("classes_are_assignable_from_Same: com.example.dup.Other"), warningsIn(other.virtualFile))
    }

    /** ArchUnit drops the superclass of an interface or annotation type, so neither is assignable to `Object`. */
    fun testInterfacesAreNotAssignableToObject() {
        addRules("objectRules.java", supported = 2)
        assertEquals(
            setOf(
                "nothing_is_assignable_to_Object: com.example.objects.Objects",
                "Object_subtypes_end_with_X: com.example.objects.Objects",
            ),
            warnings("Objects.java"),
        )
    }

    /** `resideOutsideOfPackage(s)` negates the package match of `resideInAnyPackage`, including `(*)` capture groups. */
    fun testResideOutsideOfPackageLeaves() {
        addRules("outsideRules.java", supported = 3)
        assertEquals(
            setOf("place_classes_reside_deeper: com.example.place.internal.InternalHelper"),
            warnings("InternalHelper.java"),
        )
        assertEquals(
            setOf(
                "only_internal_classes_are_helpers: com.example.place.shared.SharedHelper",
                "helpers_reside_outside_shared_packages: com.example.place.shared.SharedHelper",
                "place_classes_reside_deeper: com.example.place.shared.SharedHelper",
                "place_classes_reside_deeper: com.example.place.shared.SharedHelper\$Inner",
            ),
            warnings("SharedHelper.java"),
        )
        assertEquals(
            setOf("only_internal_classes_are_helpers: com.example.place.app.core.CoreHelper"),
            warnings("CoreHelper.java"),
        )
    }

    private fun addRules(
        fileName: String,
        supported: Int,
    ) {
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/classLeaves/$fileName"))
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), supported, discoveries.count { it.liveRule != null })
    }

    private fun warnings(fileName: String): Set<String> = warningsIn(addSource(fileName))

    private fun addSource(fileName: String): VirtualFile {
        val text = testData("javaSources/classLeaves/$fileName")
        val packagePath = Regex("""^package ([\w.]+);""", RegexOption.MULTILINE).find(text)!!.groupValues[1].replace('.', '/')
        return myFixture.addFileToProject("src/main/java/$packagePath/$fileName", text).virtualFile
    }

    /** Each rule of each warning as `rule: binary name of the class it is reported on`. */
    private fun warningsIn(file: VirtualFile): Set<String> {
        myFixture.configureFromExistingVirtualFile(file)
        val highlights = myFixture.checkedHighlighting(EXPECTED_ERRORS[file.name])
        assertOneWarningPerElementAndRequirement(highlights)
        return highlights
            .flatMapTo(mutableSetOf()) { info ->
                val rules = violatedRuleNames(info.description) ?: return@flatMapTo emptyList()
                val element = checkNotNull(myFixture.file.findElementAt(info.startOffset))
                val owner = generateSequence(PsiTreeUtil.getParentOfType(element, PsiClass::class.java, false)) {
                    PsiTreeUtil.getParentOfType(it, PsiClass::class.java, true)
                }.first { it !is PsiAnonymousClass || !PsiTreeUtil.isAncestor(it.argumentList, element, false) }
                rules.map { rule -> "$rule: ${owner.binaryName()}" }
            }
    }

    /** ClassUtil numbers a member of a local or anonymous class like a local class, which javac does not. */
    private fun PsiClass.binaryName(): String = containingClass?.takeUnless { this is PsiAnonymousClass }?.let { "${it.binaryName()}$$name" }
        ?: checkNotNull(ClassUtil.getBinaryClassName(this))

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        val EXPECTED_ERRORS = mapOf(
            "Anonymous.java" to ExpectedErrors("base types that do not resolve", "com.example.missing.Unresolved", "com.example.missing.Missing"),
            "Inherit.java" to ExpectedErrors("a superclass that does not resolve", "com.example.missing.Missing"),
            "Same.java" to ExpectedErrors("a class name declared in two source roots", "Same"),
        )
    }
}
