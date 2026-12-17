package io.github.archunitlens

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.MessageFormat
import java.util.Locale
import java.util.ResourceBundle

class ArchUnitLensBundleTest {
    @Test
    fun resolvesEnglishAndKoreanUserFacingMessages() {
        val noFallback = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT)
        val english = ResourceBundle.getBundle("messages.ArchUnitLensBundle", Locale.ENGLISH, noFallback)
        val korean = ResourceBundle.getBundle("messages.ArchUnitLensBundle", Locale.KOREAN, noFallback)

        assertEquals("Go to ArchUnit rule", english.getString("quickfix.goto.family"))
        assertEquals("ArchUnit rule로 이동", korean.getString("quickfix.goto.family"))
        assertEquals("Refresh", english.getString("toolwindow.refresh"))
        assertEquals("새로고침", korean.getString("toolwindow.refresh"))
        assertEquals("ArchUnit Lens", english.getString("settings.display.name"))
        assertEquals("ArchUnit Lens", korean.getString("settings.display.name"))
        assertEquals("Open source", english.getString("toolwindow.openSource"))
        assertEquals("소스 열기", korean.getString("toolwindow.openSource"))
        assertEquals(
            "Calls constructor ''{0}''",
            english.getString("inspection.problem.constructorCall"),
        )
        assertEquals(
            "생성자 호출: ''{0}''",
            korean.getString("inspection.problem.constructorCall"),
        )
        assertEquals(
            "Remove annotation ''{0}'' forbidden by an ArchUnit rule",
            english.getString("quickfix.removeAnnotation.name"),
        )
        assertEquals(
            "ArchUnit rule이 금지한 annotation ''{0}'' 제거",
            korean.getString("quickfix.removeAnnotation.name"),
        )
    }

    /**
     * The first two lines of a warning in both languages, formatted as the bundle formats them: the rule with its
     * requirement in single quotes, then the violation.
     */
    @Test
    fun formatsTheRuleRequirementAndViolationLinesInBothLanguages() {
        val noFallback = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT)
        val expected = mapOf(
            Locale.ENGLISH to listOf(
                "ArchUnit rule 'Rules.services': classes that 'resideInPackages(..service..)' should 'haveSimpleNameEndingWith(Service)'",
                "Class name does not end with 'Service'",
            ),
            Locale.KOREAN to listOf(
                "ArchUnit rule 'Rules.services': 'resideInPackages(..service..)'에 해당하는 클래스는 " +
                    "'haveSimpleNameEndingWith(Service)'을(를) 만족해야 합니다",
                "클래스 이름이 'Service'로 끝나지 않습니다",
            ),
        )
        expected.forEach { (locale, lines) ->
            val bundle = ResourceBundle.getBundle("messages.ArchUnitLensBundle", locale, noFallback)
            fun format(key: String, vararg arguments: Any) = MessageFormat(bundle.getString(key), locale).format(arguments)
            val requirement = format(
                "inspection.problem.requirement.selected",
                bundle.getString("inspection.problem.requirement.subject.classes"),
                "resideInPackages(..service..)",
                "haveSimpleNameEndingWith(Service)",
            )
            assertEquals(
                lines,
                listOf(format("inspection.problem.rule", "Rules.services", requirement), format("inspection.problem.class.missingSuffix", "Service")),
            )
        }
    }
}
