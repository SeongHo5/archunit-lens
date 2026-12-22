package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import io.github.archunitlens.testing.addArchIgnoreDeclaration
import io.github.archunitlens.testing.testData

/** `@ArchIgnore` on a rule or on its class removes the rule. */
class ArchIgnoreParserTest : ArchRuleParserTestCase() {
    fun testArchIgnoreOmitsFieldAndDeclaringClassRulesButKeepsActiveSiblings() {
        myFixture.addArchIgnoreDeclaration()
        val sources = ArchRuleSourceFinder.findInFile(configureJava(testData("archIgnore/Rules.java")))
        // Members of an @ArchIgnore class stay found, flagged, because a test class that inherits or includes them
        // still runs them; project discovery leaves them out when nothing else runs them.
        assertEquals(listOf("active_sibling", "active_nested"), sources.filterNot { it.declaringClassIgnored }.map { it.ruleName })
        assertEquals(listOf("ignored_class", "ignored_nested"), sources.filter { it.declaringClassIgnored }.map { it.ruleName })
        assertTrue(sources.all { ArchRuleParser.discover(it)?.liveRule != null })
        val service = project.service<ArchRuleProjectService>()
        assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
        // Two fields carry @ArchIgnore themselves and two belong to an @ArchIgnore class that no test class runs.
        assertEquals(4, service.scanMetrics().archIgnoredMembers)
        assertEquals(2, service.scanMetrics().archRuleSources)
    }

    fun testArchIgnoreDoesNotDisableRulesForUnrelatedOrShadowedAnnotations() {
        myFixture.addArchIgnoreDeclaration()
        myFixture.addFileToProject("src/test/java/com/example/fake/ArchIgnore.java", testData("archIgnore/UnrelatedArchIgnore.java"))
        val sources = ArchRuleSourceFinder.findInFile(configureJava(testData("archIgnore/UnrelatedRules.java")))
        assertEquals(listOf("active_unrelated", "active_shadowed"), sources.map { it.ruleName })
        assertTrue(sources.all { ArchRuleParser.discover(it)?.liveRule != null })
    }
}
