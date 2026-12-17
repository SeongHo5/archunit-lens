package io.github.archunitlens.inspections

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.codeInspection.SuppressionUtil
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnnotationMemberValue
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiDeclarationStatement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaDocumentedElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiLocalVariable
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifierList
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiStatement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiVariable
import com.intellij.psi.javadoc.PsiDocComment
import com.intellij.psi.javadoc.PsiDocTag
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.isInJavaSourceRoot

/**
 * Marks each place in Java code where a suppression of an ArchUnit Lens inspection is written, because suppression
 * hides only the editor warning: the ArchUnit test still reports the violation, and a defective rule stays defective.
 *
 * It is a separate inspection so that suppressing `ArchUnitLens` or `ArchUnitLensRuleLint` cannot hide it and it can
 * be turned off on its own. It reports only the forms that the Java suppressor of the platform honors: the id in the
 * first attribute of `java.lang.SuppressWarnings` on a class, method, field, local variable, parameter, or record
 * component, in a `//noinspection` line comment right before a statement or the package statement (which
 * [PackageStatementSuppressor] reads), and in the first `@noinspection` tag of a class, method, or field doc comment, or of
 * the doc comment of a package statement from IntelliJ IDEA 2026.2. It reads only the inspected file.
 */
class ArchUnitLensSuppressionInspection : LocalInspectionTool() {
    override fun getShortName() = SHORT_NAME

    override fun getDisplayName() = ArchUnitLensBundle.message("suppression.display.name")

    override fun getGroupDisplayName() = ArchUnitLensBundle.message("inspection.group.name")

    override fun buildVisitor(
        holder: ProblemsHolder,
        isOnTheFly: Boolean,
    ): PsiElementVisitor {
        // Resolving the annotation and a constant id needs the indexes.
        if (DumbService.isDumb(holder.project)) return PsiElementVisitor.EMPTY_VISITOR
        val javaFile = holder.file as? PsiJavaFile ?: return PsiElementVisitor.EMPTY_VISITOR
        val virtualFile = javaFile.virtualFile ?: return PsiElementVisitor.EMPTY_VISITOR
        if (!ProjectFileIndex.getInstance(holder.project).isInJavaSourceRoot(virtualFile)) return PsiElementVisitor.EMPTY_VISITOR
        // An id can also come from a constant declared in another file, so `SuppressWarnings` alone admits the file too.
        val text = javaFile.viewProvider.contents
        if (!StringUtil.contains(text, ID_PREFIX) && !StringUtil.contains(text, SUPPRESS_WARNINGS)) return PsiElementVisitor.EMPTY_VISITOR

        return object : JavaElementVisitor() {
            override fun visitAnnotation(annotation: PsiAnnotation) {
                if (annotation.nameReferenceElement?.referenceName != SUPPRESS_WARNINGS) return
                if (!annotation.annotatesASuppressionScope()) return
                if (!annotation.hasQualifiedName(SUPPRESS_WARNINGS_NAME)) return
                // The platform reads the first attribute only.
                annotation.parameterList.attributes.firstOrNull()?.value?.ids()?.forEach { value -> reportIds(value, value.idText()) }
            }

            override fun visitComment(comment: PsiComment) {
                if (comment is PsiDocComment) return
                val chars = comment.node.chars
                if (!StringUtil.contains(chars, NOINSPECTION_TAG) || !StringUtil.contains(chars, ID_PREFIX)) return
                // The package statement is no PsiStatement; PackageStatementSuppressor reads the comment before it.
                val next = PsiTreeUtil.skipWhitespacesForward(comment)
                if (next !is PsiStatement && next !is PsiPackageStatement) return
                val matcher = SuppressionUtil.SUPPRESS_IN_LINE_COMMENT_PATTERN.matcher(chars)
                if (!matcher.matches()) return
                reportIdTokens(comment, matcher.group(1), matcher.start(1))
            }

            override fun visitDocTag(tag: PsiDocTag) {
                if (tag.name != NOINSPECTION_TAG) return
                val docComment = tag.parent as? PsiDocComment ?: return
                // The platform reads only the first such tag of a class, method, or field.
                val owner = docComment.documentedDeclaration()
                if (owner !is PsiClass && owner !is PsiMethod && owner !is PsiField && !docComment.isReadFromPackageStatement()) return
                if (docComment.findTagByName(NOINSPECTION_TAG) != tag) return
                val tagStart = tag.textRange.startOffset
                tag.dataElements.forEach { value -> reportIdTokens(tag, value.text, value.textRange.startOffset - tagStart) }
            }

            /** Reports each id of this plugin in [idList], which starts at [offset] in [element], at its own range. */
            private fun reportIdTokens(
                element: PsiElement,
                idList: String,
                offset: Int,
            ) {
                pluginIds(idList).forEach { (range, key) ->
                    holder.registerProblem(element, range.shiftRight(offset), ArchUnitLensBundle.message(key))
                }
            }

            /** Reports each id of this plugin in the string value [element] once, on the whole value. */
            private fun reportIds(
                element: PsiElement,
                idList: String?,
            ) {
                pluginIds(idList ?: return).mapTo(LinkedHashSet()) { it.second }.forEach { key ->
                    holder.registerProblem(element, ArchUnitLensBundle.message(key))
                }
            }
        }
    }

    private companion object {
        const val SHORT_NAME = "ArchUnitLensSuppression"
    }
}

/** The text every suppression id of this plugin starts with; a file without it can only name one through a constant. */
private const val ID_PREFIX = "ArchUnitLens"
private const val SUPPRESS_WARNINGS = "SuppressWarnings"
private const val SUPPRESS_WARNINGS_NAME = "java.lang.SuppressWarnings"
private const val NOINSPECTION_TAG = "noinspection"

/** The suppression ids of this plugin and the notice for each. */
private val MESSAGE_KEYS = mapOf(
    "ArchUnitLens" to "suppression.notice.inspection",
    "ArchUnitLensRuleLint" to "suppression.notice.ruleLint",
)

/** The platform splits a list of ids at commas, spaces, and brackets, and trims each part. */
private val ID_TOKEN = Regex("[^, \\[\\]]+")

/** The range in [idList] and the message key of each id of this plugin that [idList] names. */
private fun pluginIds(idList: String): Sequence<Pair<TextRange, String>> = ID_TOKEN.findAll(idList).mapNotNull { token ->
    val id = token.value.trim()
    val key = MESSAGE_KEYS[id] ?: return@mapNotNull null
    TextRange.from(token.range.first + token.value.indexOf(id), id.length) to key
}

/**
 * Whether the platform reads this annotation for suppression: on a class, method, field, local variable, parameter, or
 * record component.
 * It reads neither a type parameter nor the package statement of `package-info.java`.
 */
private fun PsiAnnotation.annotatesASuppressionScope(): Boolean = when ((parent as? PsiModifierList)?.parent) {
    is PsiTypeParameter -> false
    is PsiClass, is PsiMethod, is PsiField, is PsiLocalVariable, is PsiParameter, is PsiRecordComponent -> true
    else -> false
}

/**
 * The declaration this doc comment documents. The doc comment of a local class is not part of the class but precedes
 * its declaration statement, where the platform finds it too.
 */
private fun PsiDocComment.documentedDeclaration(): PsiElement? = owner
    ?: (PsiTreeUtil.skipWhitespacesForward(this) as? PsiDeclarationStatement)?.declaredElements?.singleOrNull() as? PsiClass

/**
 * Whether the platform reads this doc comment for the package statement that follows it. That is so from IntelliJ IDEA 2026.2,
 * where `PsiPackageStatement` is a `PsiJavaDocumentedElement` whose doc comment is the element before it; earlier, the comment
 * suppresses nothing.
 */
private fun PsiDocComment.isReadFromPackageStatement(): Boolean = (PsiTreeUtil.skipWhitespacesForward(this) as? PsiPackageStatement).let { it is PsiJavaDocumentedElement && it.docComment == this }

/** The values of an annotation attribute, one per element of an array initializer. */
private fun PsiAnnotationMemberValue.ids(): List<PsiAnnotationMemberValue> = if (this is PsiArrayInitializerMemberValue) initializers.toList() else listOf(this)

/** The id text of a value the way the platform reads it: a string literal, or a reference to a string constant. */
private fun PsiAnnotationMemberValue.idText(): String? = when (this) {
    is PsiLiteralExpression -> value as? String
    is PsiReferenceExpression -> (resolve() as? PsiVariable)?.computeConstantValue() as? String
    else -> null
}
