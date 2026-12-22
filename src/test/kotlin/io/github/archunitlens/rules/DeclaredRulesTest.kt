package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.testing.testData
import java.util.concurrent.atomic.AtomicInteger

/** Finding the rule that a member declares among the discovered rules of its file. */
class DeclaredRulesTest : ArchRuleProjectServiceTestCase() {
    fun testDeclaredRulesRestoreOnlyThePointersOfMembersWithTheLookedUpName() {
        addArchTestAnnotation()
        val file = addArchitectureRules("NamedRules.java", testData("archrules/membersWithSharedNames.java"))
        val service = project.service<ArchRuleProjectService>()
        val restores = AtomicInteger()
        val declaredRules = DeclaredRules(service.declaredRulesOf(file).map { it.countingPointerRestores(restores) })
        val members = PsiTreeUtil.findChildrenOfAnyType(file, PsiField::class.java, PsiMethod::class.java).toList()

        val found = members.associate { member -> member.memberLabel() to declaredRules.discoveryOf(member)?.id }

        assertEquals(
            mapOf(
                "NamedRules.first" to RuleId("NamedRules", RuleMemberKind.FIELD, "first"),
                "NamedRules.second" to RuleId("NamedRules", RuleMemberKind.FIELD, "second"),
                "NamedRules.third" to RuleId("NamedRules", RuleMemberKind.FIELD, "third"),
                "NamedRules.rule" to RuleId("NamedRules", RuleMemberKind.FIELD, "rule"),
                "NamedRules.rule()" to RuleId("NamedRules", RuleMemberKind.METHOD, "rule"),
                "Nested.rule" to RuleId("NamedRules\$Nested", RuleMemberKind.FIELD, "rule"),
            ),
            found,
        )
        // One restore per member with a unique name; Nested.rule also restores the field of the same name before it.
        // A scan over the file's discoveries in order would restore 1 + 2 + ... + 6 = 21 pointers.
        assertEquals(7, restores.get())
    }

    private fun ArchRuleProjectService.declaredRulesOf(file: PsiFile): List<DiscoveredArchRule> = discoveries().filter { it.descriptor.sourcePointer.virtualFile == file.virtualFile }

    private fun DiscoveredArchRule.countingPointerRestores(restores: AtomicInteger): DiscoveredArchRule {
        @Suppress("UNCHECKED_CAST")
        val pointer = descriptor.sourcePointer as SmartPsiElementPointer<PsiElement>
        val counting = object : SmartPsiElementPointer<PsiElement> by pointer {
            override fun getElement(): PsiElement? {
                restores.incrementAndGet()
                return pointer.element
            }
        }
        return copy(descriptor = descriptor.copy(sourcePointer = counting))
    }

    private fun PsiMember.memberLabel(): String = "${containingClass?.name}.$name" + if (this is PsiMethod) "()" else ""
}
