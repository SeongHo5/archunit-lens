package io.github.archunitlens.ui

import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ExecutionVia
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.jvmBinaryName
import java.awt.BorderLayout
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * The details area of the Rule Overview: a one-line notice, such as why a link opened nothing, and links to the code of
 * the selected rule or rule file above the text of its details, which "Copy diagnostics" and search read as plain text.
 * While [showSection] shows it, [section], such as the violations of the selected rule, sits between the links and the
 * text, which share the remaining height.
 *
 * A link only names its [RuleOverviewNavigationTarget]; [navigate] resolves it off the EDT.
 */
internal class RuleOverviewDetailsPanel(
    private val navigate: (RuleOverviewNavigationTarget) -> Unit,
    private val section: JComponent? = null,
) : JPanel(BorderLayout()) {
    private val noticeLabel = JBLabel().apply {
        name = RULE_OVERVIEW_DETAILS_NOTICE_NAME
        foreground = UIUtil.getContextHelpForeground()
        isVisible = false
    }
    private val linksPanel = JPanel().apply {
        name = RULE_OVERVIEW_DETAILS_LINKS_NAME
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        isVisible = false
    }
    private val textArea = JBTextArea().apply {
        isEditable = false
        lineWrap = false
        text = ArchUnitLensBundle.message("toolwindow.loading")
        accessibleContext.accessibleName = ArchUnitLensBundle.message("toolwindow.details.accessibleName")
    }
    private val textScrollPane = JBScrollPane(textArea)
    private val sectionSplitter = OnePixelSplitter(true, SECTION_PROPORTION).apply { secondComponent = textScrollPane }
    private var linkTexts: List<String> = emptyList()

    /** The targets of the shown links by position; replaced without rebuilding the links when their texts stay. */
    private var linkTargets: List<RuleOverviewNavigationTarget> = emptyList()

    init {
        add(
            JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                border = JBUI.Borders.empty(DETAILS_PADDING / 2, DETAILS_PADDING)
                add(noticeLabel)
                add(linksPanel)
            },
            BorderLayout.NORTH,
        )
        add(sectionSplitter, BorderLayout.CENTER)
    }

    /** Shows [section] above the details text while [visible] is set. */
    fun showSection(visible: Boolean) {
        val first = section?.takeIf { visible }
        if (sectionSplitter.firstComponent === first) return
        sectionSplitter.firstComponent = first
        sectionSplitter.revalidate()
        sectionSplitter.repaint()
    }

    /** Shows [text] in one line above the links, or hides the line for `null`. */
    fun showNotice(text: String?) {
        noticeLabel.text = text.orEmpty()
        noticeLabel.isVisible = text != null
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

    /** A rule file, or the file of a warning that a search found. */
    class RuleFile(
        val fileUrl: String,
    ) : RuleOverviewNavigationTarget

    /** A warning that "Find violations of this rule" found at [offset] of the file of [fileUrl]. */
    class Violation(
        val fileUrl: String,
        val offset: Int,
    ) : RuleOverviewNavigationTarget
}

/** Where a [RuleOverviewNavigationTarget] leads, found by [resolve]. */
internal sealed interface RuleOverviewNavigation {
    /** The editor location to open. */
    class Open(
        val navigatable: Navigatable,
    ) : RuleOverviewNavigation

    /** The element, class, or file no longer exists: the overview lists what a source change has removed. */
    data object Gone : RuleOverviewNavigation

    /** The element exists, but in no file that an editor can open, such as a rule of the "Unknown file" group. */
    data object CannotOpen : RuleOverviewNavigation
}

/**
 * Where [this] leads. A test class whose file is not a Java file, such as a Kotlin test class, opens its file, and a
 * warning whose offset lies beyond the end of its file after an edit opens the end of the file.
 */
@RequiresReadLock
@RequiresBackgroundThread
internal fun RuleOverviewNavigationTarget.resolve(project: Project): RuleOverviewNavigation = when (this) {
    is RuleOverviewNavigationTarget.RuleSource -> pointer.element?.let { locationOf(project, it, it.textOffset) } ?: RuleOverviewNavigation.Gone
    is RuleOverviewNavigationTarget.UnevaluatedCall -> (pointer.element as? PsiField)?.let { field ->
        val call = RuleFileStatus.unevaluatedCall(field, reason)
        val offset = call?.methodExpression?.referenceNameElement?.textOffset ?: field.textOffset
        locationOf(project, field, offset)
    } ?: RuleOverviewNavigation.Gone
    is RuleOverviewNavigationTarget.TestClass -> validFile(fileUrl)?.let { file ->
        val javaFile = PsiManager.getInstance(project).findFile(file) as? PsiJavaFile
            ?: return@let RuleOverviewNavigation.Open(OpenFileDescriptor(project, file))
        val testClass = PsiTreeUtil.findChildrenOfType(javaFile, PsiClass::class.java).firstOrNull { it.jvmBinaryName == binaryName }
        locationOf(project, testClass ?: javaFile, testClass?.textOffset ?: 0)
    } ?: RuleOverviewNavigation.Gone
    is RuleOverviewNavigationTarget.RuleFile -> validFile(fileUrl)?.let { RuleOverviewNavigation.Open(OpenFileDescriptor(project, it)) }
        ?: RuleOverviewNavigation.Gone
    is RuleOverviewNavigationTarget.Violation -> validFile(fileUrl)?.let { file ->
        val length = FileDocumentManager.getInstance().getDocument(file)?.textLength ?: offset
        RuleOverviewNavigation.Open(OpenFileDescriptor(project, file, offset.coerceIn(0, length)))
    } ?: RuleOverviewNavigation.Gone
}

private fun locationOf(
    project: Project,
    element: PsiElement,
    offset: Int,
): RuleOverviewNavigation {
    if (!element.isValid) return RuleOverviewNavigation.Gone
    val file = element.containingFile?.virtualFile?.takeIf { it.isValid } ?: return RuleOverviewNavigation.CannotOpen
    return RuleOverviewNavigation.Open(OpenFileDescriptor(project, file, offset))
}

private fun validFile(url: String): VirtualFile? = VirtualFileManager.getInstance().findFileByUrl(url)?.takeIf { it.isValid }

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
private const val SECTION_PROPORTION = 0.5f
internal const val RULE_OVERVIEW_DETAILS_LINKS_NAME = "ruleOverviewDetailsLinks"
internal const val RULE_OVERVIEW_DETAILS_NOTICE_NAME = "ruleOverviewDetailsNotice"
