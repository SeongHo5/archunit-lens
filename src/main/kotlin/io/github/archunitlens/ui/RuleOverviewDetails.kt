package io.github.archunitlens.ui

import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.ui.JBUI
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ExecutionVia
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.jvmBinaryName
import java.awt.BorderLayout
import javax.swing.BoxLayout
import javax.swing.JPanel

/**
 * The details area of the Rule Overview: links to the code of the selected rule or rule file above the text of its
 * details, which "Copy diagnostics" and search read as plain text.
 *
 * A link only names its [RuleOverviewNavigationTarget]; [navigate] resolves it off the EDT. Another section, such as
 * a result list of the selected rule, can be added below the links in the same way.
 */
internal class RuleOverviewDetailsPanel(
    private val navigate: (RuleOverviewNavigationTarget) -> Unit,
) : JPanel(BorderLayout()) {
    private val linksPanel = JPanel().apply {
        name = RULE_OVERVIEW_DETAILS_LINKS_NAME
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.empty(DETAILS_PADDING / 2, DETAILS_PADDING)
        isVisible = false
    }
    private val textArea = JBTextArea().apply {
        isEditable = false
        lineWrap = false
        text = ArchUnitLensBundle.message("toolwindow.loading")
    }
    private var linkTexts: List<String> = emptyList()

    /** The targets of the shown links by position; replaced without rebuilding the links when their texts stay. */
    private var linkTargets: List<RuleOverviewNavigationTarget> = emptyList()

    init {
        add(linksPanel, BorderLayout.NORTH)
        add(JBScrollPane(textArea), BorderLayout.CENTER)
    }

    /** Shows [text] and [links]. Unchanged text keeps its caret and scroll position, and unchanged links their components. */
    fun show(
        text: String,
        links: List<RuleOverviewLink>,
    ) {
        if (textArea.text != text) {
            textArea.text = text
            textArea.caretPosition = 0
        }
        linkTargets = links.map(RuleOverviewLink::target)
        val texts = links.map(RuleOverviewLink::text)
        if (texts == linkTexts) return
        linkTexts = texts
        linksPanel.removeAll()
        texts.forEachIndexed { index, linkText ->
            linksPanel.add(ActionLink(linkText) { linkTargets.getOrNull(index)?.let(navigate) })
        }
        linksPanel.isVisible = texts.isNotEmpty()
        linksPanel.revalidate()
        linksPanel.repaint()
    }
}

/** A link of the details area: its [text] and the code it opens. */
internal class RuleOverviewLink(
    val text: String,
    val target: RuleOverviewNavigationTarget,
)

/**
 * Code that a link of the overview opens. Targets hold only the smart pointers of the discovery snapshot and
 * URLs, so building one needs no read action; [resolve] finds the code under a read action off the EDT.
 */
internal sealed interface RuleOverviewNavigationTarget {
    /** The field or method that declares a rule. */
    class RuleSource(
        val pointer: SmartPsiElementPointer<out PsiElement>,
    ) : RuleOverviewNavigationTarget

    /** The call of a rule field's chain that [reason] names; the field itself when no single call matches it. */
    class UnevaluatedCall(
        val pointer: SmartPsiElementPointer<out PsiElement>,
        val reason: UnsupportedReason,
    ) : RuleOverviewNavigationTarget

    /** The test class of JVM binary name [binaryName] in the Java file of [fileUrl]; the file when the class is gone. */
    class TestClass(
        val binaryName: String,
        val fileUrl: String,
    ) : RuleOverviewNavigationTarget

    /** A rule file. */
    class RuleFile(
        val fileUrl: String,
    ) : RuleOverviewNavigationTarget
}

/**
 * The editor location of [this], or `null` when its element, class, or file no longer exists; the overview then lists
 * a rule that a source change has removed, and a refresh lists the current rules.
 */
@RequiresReadLock
@RequiresBackgroundThread
internal fun RuleOverviewNavigationTarget.resolve(project: Project): Navigatable? = when (this) {
    is RuleOverviewNavigationTarget.RuleSource -> pointer.element?.let { locationOf(project, it, it.textOffset) }
    is RuleOverviewNavigationTarget.UnevaluatedCall -> (pointer.element as? PsiField)?.let { field ->
        val call = RuleFileStatus.unevaluatedCall(field, reason)
        val offset = call?.methodExpression?.referenceNameElement?.textOffset ?: field.textOffset
        locationOf(project, field, offset)
    }
    is RuleOverviewNavigationTarget.TestClass -> javaFile(project, fileUrl)?.let { file ->
        val testClass = PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java).firstOrNull { it.jvmBinaryName == binaryName }
        locationOf(project, testClass ?: file, testClass?.textOffset ?: 0)
    }
    is RuleOverviewNavigationTarget.RuleFile -> VirtualFileManager.getInstance().findFileByUrl(fileUrl)
        ?.takeIf { it.isValid }
        ?.let { OpenFileDescriptor(project, it) }
}

private fun locationOf(
    project: Project,
    element: PsiElement,
    offset: Int,
): Navigatable? {
    if (!element.isValid) return null
    val file = element.containingFile?.virtualFile?.takeIf { it.isValid } ?: return null
    return OpenFileDescriptor(project, file, offset)
}

private fun javaFile(
    project: Project,
    url: String,
): PsiJavaFile? {
    val file = VirtualFileManager.getInstance().findFileByUrl(url)?.takeIf { it.isValid } ?: return null
    return PsiManager.getInstance(project).findFile(file) as? PsiJavaFile
}

/**
 * The links of a rule: its declaration, the call that keeps a metadata-only field from being evaluated when its
 * reason names one, and the test classes that run it from another class. Building them reads no PSI.
 */
internal fun ruleLinks(item: RuleOverviewItem): List<RuleOverviewLink> = buildList {
    val pointer = item.discovery.descriptor.sourcePointer
    add(RuleOverviewLink(ArchUnitLensBundle.message("toolwindow.link.ruleSource", item.sourceFileName ?: item.shownName), RuleOverviewNavigationTarget.RuleSource(pointer)))
    val reason = (item.discovery.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
    val callName = ArchUnitLensRuleOverviewFormatter.unevaluatedCallName(item)
    if (reason != null && callName != null) {
        add(RuleOverviewLink(ArchUnitLensBundle.message("toolwindow.link.unevaluatedCall", callName), RuleOverviewNavigationTarget.UnevaluatedCall(pointer, reason)))
    }
    item.discovery.executionPaths
        .filter { it.via != ExecutionVia.DECLARED && it.runnableFileUrl.isNotEmpty() }
        .distinctBy { it.runnableClass to it.runnableFileUrl }
        .take(MAX_TEST_CLASS_LINKS)
        .forEach { path ->
            add(
                RuleOverviewLink(
                    ArchUnitLensBundle.message("toolwindow.link.testClass", path.runnableClass),
                    RuleOverviewNavigationTarget.TestClass(path.runnableClass, path.runnableFileUrl),
                ),
            )
        }
}

/** The link of a rule file, or none when the file is not known. */
internal fun fileLinks(group: RuleOverviewFileGroup): List<RuleOverviewLink> = listOfNotNull(
    group.fileUrl?.let { RuleOverviewLink(ArchUnitLensBundle.message("toolwindow.link.ruleFile", group.fileName), RuleOverviewNavigationTarget.RuleFile(it)) },
)

/** Test classes beyond this number are named only in the details text, which lists every test class that runs the rule. */
private const val MAX_TEST_CLASS_LINKS = 5
private const val DETAILS_PADDING = 8
internal const val RULE_OVERVIEW_DETAILS_LINKS_NAME = "ruleOverviewDetailsLinks"
