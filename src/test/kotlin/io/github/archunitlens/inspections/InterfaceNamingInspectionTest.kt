package io.github.archunitlens.inspections

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.addTestDataSources

/** A rule that requires the classes with a name suffix to be interfaces of a given type. */
class InterfaceNamingInspectionTest : ArchRuleInspectionTestCase() {
    fun testQueryMapperRuleHighlightsClassesAndNonAssignableInterfaces() {
        addArchitectureRulesFixture("queryMapperInterface")
        myFixture.addTestDataSources("stubs/queryMapper")

        configureJavaFixture("OrderQueryMapper.java", "javaSources/interfaceNaming/violations/OrderQueryMapper.java")
        assertEquals(
            listOf(
                problemMessage(
                    "query_mappers_should_be_interfaces",
                    ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"),
                ),
                problemMessage(
                    "query_mappers_should_be_interfaces",
                    ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.QueryMapper"),
                ),
            ),
            warningDescriptions(),
        )

        configureJavaFixture("UserQueryMapper.java", "javaSources/interfaceNaming/violations/UserQueryMapper.java")
        assertEquals(
            listOf(
                problemMessage(
                    "query_mappers_should_be_interfaces",
                    ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.QueryMapper"),
                ),
            ),
            warningDescriptions(),
        )
    }

    fun testQueryMapperRuleAcceptsAssignableInterfaceAndScope() {
        addArchitectureRulesFixture("queryMapperInterface")
        myFixture.addTestDataSources("stubs/queryMapper")

        configureJavaFixture("OrderQueryMapper.java", "javaSources/interfaceNaming/compliant/OrderQueryMapper.java")
        assertTrue(warningDescriptions().isEmpty())

        configureJavaFixture("ExternalQueryMapper.java", "javaSources/interfaceNaming/compliant/ExternalQueryMapper.java")
        assertTrue(warningDescriptions().isEmpty())
    }
}
