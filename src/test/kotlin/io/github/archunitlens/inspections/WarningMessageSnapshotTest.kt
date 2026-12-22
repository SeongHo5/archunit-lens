package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.xml.util.XmlStringUtil
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.util.Locale

/**
 * Pins the whole text of one warning per rule family as the editor shows it: the line that names the rule and states
 * what it requires, the line that states the violation, and the reason line of a rule with `because(...)`; and for the
 * warning that several rules share, the line of each rule, the violation once, and the reason of each rule after its
 * name. The quick fixes are pinned with them, so a change of the text cannot change the fixes unnoticed.
 */
class WarningMessageSnapshotTest : BasePlatformTestCase() {
    private var defaultLocale: Locale? = null

    override fun setUp() {
        defaultLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/example/rules/MessageRules.java", RULES)
        myFixture.addFileToProject("com/example/util/Util.java", UTIL)
        myFixture.addFileToProject("com/example/infrastructure/Infra.java", "package com.example.infrastructure;\n\npublic class Infra {}\n")
        myFixture.addFileToProject("com/example/annotations/Internal.java", "package com.example.annotations;\n\npublic @interface Internal {}\n")
        myFixture.addFileToProject(
            "com/example/annotations/Legacy.java",
            "package com.example.annotations;\n\n@Internal\npublic @interface Legacy {}\n",
        )
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    override fun tearDown() {
        try {
            super.tearDown()
        } finally {
            defaultLocale?.let(Locale::setDefault)
        }
    }

    fun testClassDeclarationConventionsNameTheRequirementTheViolationAndTheReason() {
        assertWarnings(
            "com/example/service/OrderHandler.java",
            "package com.example.service;\n\npublic class OrderHandler {}\n",
            Warning(
                "OrderHandler",
                "ArchUnit rule 'MessageRules.services_end_with_Service': " +
                    "classes that reside in a package '..service..' should have simple name ending with 'Service'",
                "Class name does not end with 'Service'",
                "Reason: keep names uniform",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.services_end_with_Service'", "Rename class to end with 'Service'"),
            ),
        )
        assertWarnings(
            "com/example/port/OrderPort.java",
            "package com.example.port;\n\npublic class OrderPort {}\n",
            Warning(
                "OrderPort",
                "ArchUnit rule 'MessageRules.ports_are_interfaces': classes that reside in a package '..port..' should be interfaces",
                "Type is not an interface",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.ports_are_interfaces'"),
            ),
        )
    }

    fun testMemberConventionsNameTheRequirementAndTheViolation() {
        assertWarnings(
            "com/example/factory/Widgets.java",
            "package com.example.factory;\n\npublic class Widgets {\n    int legacyCount;\n\n    public Widgets() {}\n}\n",
            Warning(
                "legacyCount",
                "ArchUnit rule 'MessageRules.no_legacy_fields': no fields should have name matching 'legacy.*'",
                "Member satisfies 'haveNameMatching(legacy.*)'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.no_legacy_fields'"),
            ),
            Warning(
                "Widgets",
                "ArchUnit rule 'MessageRules.factory_constructors_are_private': " +
                    "constructors that are declared in classes that reside in a package '..factory..' should be private",
                "Constructor is not private",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.factory_constructors_are_private'"),
            ),
        )
    }

    fun testCodeAccessRulesNameTheRequirementAndTheAccessedMember() {
        assertWarnings(
            "com/example/client/Client.java",
            CLIENT,
            Warning(
                "counter",
                "ArchUnit rule 'MessageRules.no_Util_counter': no classes should access field Util.counter",
                "Accesses field 'com.example.util.Util.counter'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.no_Util_counter'"),
            ),
            Warning(
                "reset",
                "ArchUnit rule 'MessageRules.no_Util_reset': no classes should call method Util.reset()",
                "Calls method 'com.example.util.Util.reset()'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.no_Util_reset'"),
            ),
            Warning(
                "Util",
                "ArchUnit rule 'MessageRules.no_new_Util': no classes should call constructor Util.<init>()",
                "Calls constructor 'com.example.util.Util()'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.no_new_Util'"),
            ),
        )
    }

    /**
     * The rule line states the text of `as(...)`, as ArchUnit's rule description does, and the requirement of ArchUnit
     * Lens in the notation of the Rule Overview for a rule with a node that has no ArchUnit wording, such as an array
     * parameter type, whose class literal ArchUnit writes by its JVM name.
     */
    fun testRuleLineStatesTheAsDescriptionOrTheLensRequirementWithoutArchUnitWording() {
        assertWarnings(
            "com/example/client/Finder.java",
            "package com.example.client;\n\nclass Finder {\n    void run() {\n        com.example.util.Util.find(null);\n    }\n}\n",
            Warning(
                "find",
                "ArchUnit rule 'MessageRules.no_Util_find': no classes should 'callMethod(com.example.util.Util.find(int[]))'",
                "Calls method 'com.example.util.Util.find(int[])'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.no_Util_find'"),
            ),
        )
        assertWarnings(
            "com/example/gateway/Gateway.java",
            "package com.example.gateway;\n\npublic class Gateway {}\n",
            Warning(
                "Gateway",
                "ArchUnit rule 'MessageRules.gateways_are_interfaces': gateways are ports",
                "Type is not an interface",
                "Reason: ADR 9",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.gateways_are_interfaces'"),
            ),
        )
    }

    /** The implicit `super()` of a class without a constructor (#139) is reported on its name in the same structure. */
    fun testImplicitSuperCallNamesTheRequirementAndTheCalledConstructor() {
        assertWarnings(
            "com/example/client/Child.java",
            "package com.example.client;\n\npublic class Child extends com.example.util.Util {}\n",
            Warning(
                "Child",
                "ArchUnit rule 'MessageRules.no_new_Util': no classes should call constructor Util.<init>()",
                "Calls constructor 'com.example.util.Util()'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.no_new_Util'"),
            ),
        )
    }

    fun testDependencyBansNameTheRequirementAndTheDependency() {
        assertWarnings(
            "com/example/domain/Account.java",
            "package com.example.domain;\n\npublic class Account {\n    private com.example.infrastructure.Infra infra;\n}\n",
            Warning(
                "com.example.infrastructure.Infra",
                "ArchUnit rule 'MessageRules.domain_must_not_depend_on_infrastructure': " +
                    "no classes that reside in a package '..domain..' should depend on classes that reside in a package '..infrastructure..'",
                "Dependency on 'com.example.infrastructure.Infra' (field type), whose package matches '..infrastructure..'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.domain_must_not_depend_on_infrastructure'"),
            ),
        )
    }

    fun testMetaAnnotationRulesNameTheRequirementAndTheMetaAnnotation() {
        assertWarnings(
            "com/example/api/OldApi.java",
            "package com.example.api;\n\nimport com.example.annotations.Legacy;\n\n@Legacy\npublic class OldApi {}\n",
            Warning(
                "@Legacy",
                "ArchUnit rule 'MessageRules.api_is_not_Internal': " +
                    "classes that reside in a package '..api..' should not be meta-annotated with @Internal",
                "Type is meta-annotated with 'com.example.annotations.Internal'",
                fixes = listOf("Go to ArchUnit rule 'MessageRules.api_is_not_Internal'", "Remove annotation 'Legacy' forbidden by an ArchUnit rule"),
            ),
        )
    }

    fun testRulesThatShareAViolationShareOneWarningThatNamesTheRequirementOfEach() {
        assertWarnings(
            "com/example/billing/Invoice.java",
            "package com.example.billing;\n\npublic class Invoice {}\n",
            Warning(
                "Invoice",
                "ArchUnit rule 'MessageRules.all_billing_types_end_with_Service': " +
                    "classes that reside in a package 'com.example.billing..' should have simple name ending with 'Service'",
                "ArchUnit rule 'MessageRules.billing_classes_end_with_Service': " +
                    "classes that reside in a package '..billing..' should have simple name ending with 'Service'",
                "Class name does not end with 'Service'",
                "Reason for 'MessageRules.all_billing_types_end_with_Service': ADR 7",
                fixes = listOf(
                    "Go to ArchUnit rule 'MessageRules.all_billing_types_end_with_Service'",
                    "Go to ArchUnit rule 'MessageRules.billing_classes_end_with_Service'",
                    "Rename class to end with 'Service'",
                ),
            ),
        )
    }

    /**
     * The tooltip is HTML: the platform wraps the description, escaped by `XmlStringUtil.escapeString`, so markup in a
     * reason is shown as text, never rendered.
     */
    fun testTooltipEscapesTheDescriptionForHtml() {
        val target = myFixture.addFileToProject("com/example/markup/Page.java", "package com.example.markup;\n\npublic class Page {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)
        val warning = myFixture.checkedHighlighting().archUnitLensWarnings().single()
        val description = warning.description.orEmpty()
        assertEquals(
            listOf(
                "ArchUnit rule 'MessageRules.markup_is_interfaces': classes that reside in a package '..markup..' should be interfaces",
                "Type is not an interface",
                "Reason: use <b>ports</b> & adapters",
            ),
            description.lines(),
        )
        val tooltip = warning.toolTip.orEmpty()
        assertTrue(tooltip, tooltip.startsWith("<html>"))
        assertTrue(tooltip, tooltip.contains(XmlStringUtil.escapeString(description)))
        assertFalse(tooltip, tooltip.contains("<b>"))
    }

    private data class Warning(val anchor: String, val lines: List<String>, val fixes: List<String>) {
        constructor(anchor: String, vararg lines: String, fixes: List<String>) : this(anchor, lines.toList(), fixes)
    }

    private fun assertWarnings(path: String, text: String, vararg expected: Warning) {
        val target = myFixture.addFileToProject(path, text)
        myFixture.configureFromExistingVirtualFile(target.virtualFile)
        val highlights = myFixture.checkedHighlighting()
        val actual = highlights.archUnitLensWarnings().sortedBy { it.startOffset }.map { info ->
            Warning(myFixture.file.text.substring(info.startOffset, info.endOffset), info.description.orEmpty().lines(), info.fixTexts())
        }
        assertEquals(expected.toList(), actual)
        actual.forEach { warning ->
            val rules = violatedRuleLabels(warning.lines.joinToString("\n")).orEmpty()
            assertTrue("No rule line in $warning", rules.isNotEmpty())
            assertTrue("No violation line in $warning", violationLine(warning.lines.joinToString("\n")).orEmpty().isNotBlank())
        }
        assertOneWarningPerElementAndRequirement(highlights)
    }

    private fun HighlightInfo.fixTexts(): List<String> {
        val fixes = mutableListOf<String>()
        findRegisteredQuickFix { descriptor, _ ->
            fixes += descriptor.action.text
            null
        }
        return fixes.sorted()
    }
}

private val RULES = """
    package com.example.rules;

    import com.example.annotations.Internal;
    import com.example.util.Util;
    import com.tngtech.archunit.junit.AnalyzeClasses;
    import com.tngtech.archunit.junit.ArchTest;
    import com.tngtech.archunit.lang.ArchRule;
    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

    @AnalyzeClasses(packages = "")
    public class MessageRules {
        @ArchTest
        static final ArchRule services_end_with_Service = classes().that().resideInAPackage("..service..")
                .should().haveSimpleNameEndingWith("Service").because("keep names uniform");

        @ArchTest
        static final ArchRule ports_are_interfaces = classes().that().resideInAPackage("..port..").should().beInterfaces();

        @ArchTest
        static final ArchRule factory_constructors_are_private = constructors().that()
                .areDeclaredInClassesThat().resideInAPackage("..factory..").should().bePrivate();

        @ArchTest
        static final ArchRule no_legacy_fields = noFields().should().haveNameMatching("legacy.*");

        @ArchTest
        static final ArchRule no_Util_counter = noClasses().should().accessField(Util.class, "counter");

        @ArchTest
        static final ArchRule no_Util_reset = noClasses().should().callMethod(Util.class, "reset");

        @ArchTest
        static final ArchRule no_new_Util = noClasses().should().callConstructor(Util.class);

        @ArchTest
        static final ArchRule domain_must_not_depend_on_infrastructure = noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

        @ArchTest
        static final ArchRule api_is_not_Internal = classes().that().resideInAPackage("..api..")
                .should().notBeMetaAnnotatedWith(Internal.class);

        @ArchTest
        static final ArchRule markup_is_interfaces = classes().that().resideInAPackage("..markup..").should().beInterfaces()
                .because("use <b>ports</b> & adapters");

        @ArchTest
        static final ArchRule billing_classes_end_with_Service = classes().that().resideInAPackage("..billing..")
                .should().haveSimpleNameEndingWith("Service");

        @ArchTest
        static final ArchRule all_billing_types_end_with_Service = classes().that().resideInAPackage("com.example.billing..")
                .should().haveSimpleNameEndingWith("Service").because("ADR 7");

        @ArchTest
        static final ArchRule no_Util_find = noClasses().should().callMethod(Util.class, "find", int[].class);

        @ArchTest
        static final ArchRule gateways_are_interfaces = classes().that().resideInAPackage("..gateway..").should().beInterfaces()
                .as("gateways are ports").because("ADR 9");
    }
""".trimIndent()

private val UTIL = """
    package com.example.util;

    public class Util {
        public static int counter;

        public static void reset() {}

        public static void find(int[] ids) {}

        public Util() {}
    }
""".trimIndent()

private val CLIENT = """
    package com.example.client;

    import com.example.util.Util;

    class Client {
        void run() {
            int count = Util.counter;
            Util.reset();
            new Util();
        }
    }
""".trimIndent()
