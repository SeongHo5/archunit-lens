package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiCatchSection
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDeconstructionList
import com.intellij.psi.PsiDeconstructionPattern
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiForeachStatement
import com.intellij.psi.PsiInstanceOfExpression
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifierList
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiParameterList
import com.intellij.psi.PsiPattern
import com.intellij.psi.PsiPrimaryPattern
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiReferenceList
import com.intellij.psi.PsiResourceList
import com.intellij.psi.PsiResourceListElement
import com.intellij.psi.PsiSwitchStatement
import com.intellij.psi.PsiTryStatement
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeElement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiTypeTestPattern
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import java.util.EnumMap
import java.util.function.Consumer

/**
 * Resolution calls that one inspection pass over a file made, the problems it registered on method calls, and all
 * problems it registered: [methodCallProblems] and [problems] count each rule of a shared warning, [methodCallWarnings]
 * the warnings themselves.
 *
 * Without a dependency rule for the file, the inspection only needs to resolve the references whose name can match a
 * code-access rule, so these counts depend on the rules and not on how many unrelated references the file holds. With
 * dependency rules, every reference, call, and construction is resolved at most once, however many rules apply.
 * [constructorResolves] counts resolutions of the constructor and of the class reference of a construction.
 */
internal data class ResolutionCounts(
    val fieldResolves: Int,
    val methodResolves: Int,
    val constructorResolves: Int,
    val methodCallProblems: Int,
    val methodCallWarnings: Int,
    val problems: Int,
) {
    val total: Int get() = fieldResolves + methodResolves + constructorResolves
}

/**
 * Runs the inspection visitor once over every reference, call, and construction in [file], counting the resolution
 * calls the visitor makes on them. This is the counting mechanism of the code-access prefilter timing test, without its
 * timing. With [withheld], the visitor collects its withheld verdicts as an editor pass does.
 */
internal fun countInspectionResolutions(
    file: PsiJavaFile,
    withheld: WithheldVerdictCollector? = null,
): ResolutionCounts {
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, false)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld) as JavaElementVisitor
    var fieldResolves = 0
    var methodResolves = 0
    var constructorResolves = 0
    val references = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).map { reference ->
        object : PsiReferenceExpression by reference {
            override fun resolve(): PsiElement? {
                fieldResolves++
                return reference.resolve()
            }
        }
    }
    val calls = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).map { call ->
        object : PsiMethodCallExpression by call {
            override fun resolveMethod(): PsiMethod? {
                methodResolves++
                return call.resolveMethod()
            }
        }
    }
    val constructions = PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).map { expression ->
        object : PsiNewExpression by expression {
            override fun resolveConstructor(): PsiMethod? {
                constructorResolves++
                return expression.resolveConstructor()
            }

            override fun getClassReference(): PsiJavaCodeReferenceElement? = expression.classReference?.let { reference ->
                object : PsiJavaCodeReferenceElement by reference {
                    override fun resolve(): PsiElement? {
                        constructorResolves++
                        return reference.resolve()
                    }
                }
            }
        }
    }

    references.forEach(visitor::visitReferenceExpression)
    calls.forEach(visitor::visitMethodCallExpression)
    constructions.forEach(visitor::visitNewExpression)

    // A warning that several rules share counts once per rule, as a warning per rule did before rules shared warnings.
    val methodCallResults = holder.results.filter { it.psiElement?.parent?.parent is PsiMethodCallExpression }
    val methodCallProblems = methodCallResults.sumOf { violatedRuleNames(it.descriptionTemplate).orEmpty().size }
    val problems = holder.results.sumOf { violatedRuleNames(it.descriptionTemplate).orEmpty().size }
    return ResolutionCounts(fieldResolves, methodResolves, constructorResolves, methodCallProblems, methodCallResults.size, problems)
}

/**
 * Runs the inspection visitor once over every `catch` section of [file] and counts the reads of its `try` statement and
 * its parameter, which come before the caught type is resolved.
 */
internal fun countCatchSectionReads(file: PsiJavaFile): Int {
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, false)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
    var reads = 0
    PsiTreeUtil.findChildrenOfType(file, PsiCatchSection::class.java).forEach { section ->
        visitor.visitCatchSection(
            object : PsiCatchSection by section {
                override fun getTryStatement(): PsiTryStatement {
                    reads++
                    return section.tryStatement
                }

                override fun getParameter(): PsiParameter? {
                    reads++
                    return section.parameter
                }
            },
        )
    }
    return reads
}

/**
 * Runs the inspection visitor once over every named class and every field in [file], and counts the reads that only the
 * accesses that javac generates need: the constructors of a class and whether a field has an initializer.
 */
internal fun countGeneratedAccessReads(file: PsiJavaFile): Int {
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, false)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
    var reads = 0
    PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java)
        .filter { it !is PsiTypeParameter && it !is PsiAnonymousClass }
        .forEach { aClass ->
            visitor.visitClass(
                object : PsiClass by aClass {
                    override fun getConstructors(): Array<PsiMethod> {
                        reads++
                        return aClass.constructors
                    }
                },
            )
        }
    PsiTreeUtil.findChildrenOfType(file, PsiField::class.java).filter { it !is PsiEnumConstant }.forEach { field ->
        visitor.visitField(
            object : PsiField by field {
                override fun hasInitializer(): Boolean {
                    reads++
                    return field.hasInitializer()
                }
            },
        )
    }
    return reads
}

/** The parts of a file, other than references, calls, and constructions, that dependency rules resolve. */
internal enum class DependencyPath {
    CLASS_HEADER,
    FIELD,
    METHOD_SIGNATURE,
    ANNOTATIONS,
    ENHANCED_FOR,
    TRY_WITH_RESOURCES,
    ENUM_SWITCH,
    PATTERNS,
}

/**
 * Runs the inspection visitor once over every named class, field, method, enhanced `for`, resource list, `switch`
 * statement, `instanceof`, and pattern in [file], and counts per [DependencyPath] the reads that come before a
 * resolution: the supertypes and type parameters of a class, the type of a field, the signature of a method, the
 * annotations of all three, the iterated value, the resources, the selector, and the checked type.
 *
 * Other rules may read the same parts; those reads do not depend on how many dependency rules apply. A nested type
 * pattern is visited inside a wrapper of its deconstruction list that holds the counting pattern, so that the pattern
 * is found among the components of its record pattern.
 */
internal fun countDependencyPathQueries(file: PsiJavaFile): Map<DependencyPath, Int> {
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, false)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
    val counts = DependencyPath.entries.associateWithTo(EnumMap(DependencyPath::class.java)) { 0 }

    fun <T> read(path: DependencyPath, value: T): T {
        counts[path] = counts.getValue(path) + 1
        return value
    }

    PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java)
        .filter { it !is PsiTypeParameter && it !is PsiAnonymousClass }
        .forEach { aClass ->
            visitor.visitClass(
                object : PsiClass by aClass {
                    override fun getExtendsList(): PsiReferenceList? = read(DependencyPath.CLASS_HEADER, aClass.extendsList)

                    override fun getImplementsList(): PsiReferenceList? = read(DependencyPath.CLASS_HEADER, aClass.implementsList)

                    override fun getTypeParameters(): Array<PsiTypeParameter> = read(DependencyPath.CLASS_HEADER, aClass.typeParameters)

                    override fun getModifierList(): PsiModifierList? = read(DependencyPath.ANNOTATIONS, aClass.modifierList)
                },
            )
        }
    PsiTreeUtil.findChildrenOfType(file, PsiField::class.java).filter { it !is PsiEnumConstant }.forEach { field ->
        visitor.visitField(
            object : PsiField by field {
                override fun getType(): PsiType = read(DependencyPath.FIELD, field.type)

                override fun getTypeElement(): PsiTypeElement? = read(DependencyPath.FIELD, field.typeElement)

                override fun getModifierList(): PsiModifierList? = read(DependencyPath.ANNOTATIONS, field.modifierList)
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiMethod::class.java).forEach { method ->
        visitor.visitMethod(
            object : PsiMethod by method {
                override fun getReturnType(): PsiType? = read(DependencyPath.METHOD_SIGNATURE, method.returnType)

                override fun getReturnTypeElement(): PsiTypeElement? = read(DependencyPath.METHOD_SIGNATURE, method.returnTypeElement)

                override fun getParameterList(): PsiParameterList = read(DependencyPath.METHOD_SIGNATURE, method.parameterList)

                override fun getThrowsList(): PsiReferenceList = read(DependencyPath.METHOD_SIGNATURE, method.throwsList)

                override fun getTypeParameters(): Array<PsiTypeParameter> = read(DependencyPath.METHOD_SIGNATURE, method.typeParameters)

                override fun getModifierList(): PsiModifierList = read(DependencyPath.ANNOTATIONS, method.modifierList)
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiForeachStatement::class.java).forEach { statement ->
        visitor.visitForeachStatement(
            object : PsiForeachStatement by statement {
                override fun getIteratedValue(): PsiExpression? = read(DependencyPath.ENHANCED_FOR, statement.iteratedValue)
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiResourceList::class.java).forEach { resourceList ->
        visitor.visitResourceList(
            object : PsiResourceList by resourceList {
                override fun iterator(): MutableIterator<PsiResourceListElement> = read(DependencyPath.TRY_WITH_RESOURCES, resourceList.iterator())

                override fun forEach(action: Consumer<in PsiResourceListElement>) {
                    read(DependencyPath.TRY_WITH_RESOURCES, resourceList).forEach(action)
                }
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiSwitchStatement::class.java).forEach { statement ->
        visitor.visitSwitchStatement(
            object : PsiSwitchStatement by statement {
                override fun getExpression(): PsiExpression? = read(DependencyPath.ENUM_SWITCH, statement.expression)
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiInstanceOfExpression::class.java).forEach { expression ->
        visitor.visitInstanceOfExpression(
            object : PsiInstanceOfExpression by expression {
                override fun getCheckType(): PsiTypeElement? = read(DependencyPath.PATTERNS, expression.checkType)

                override fun getPattern(): PsiPrimaryPattern? = read(DependencyPath.PATTERNS, expression.pattern)
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiDeconstructionPattern::class.java).forEach { pattern ->
        visitor.visitDeconstructionPattern(
            object : PsiDeconstructionPattern by pattern {
                override fun getTypeElement(): PsiTypeElement = read(DependencyPath.PATTERNS, pattern.typeElement)
            },
        )
    }
    PsiTreeUtil.findChildrenOfType(file, PsiTypeTestPattern::class.java).forEach { pattern ->
        lateinit var counting: PsiTypeTestPattern
        val list = (pattern.parent as? PsiDeconstructionList)?.let { list ->
            object : PsiDeconstructionList by list {
                override fun getDeconstructionComponents(): Array<PsiPattern> = list.deconstructionComponents
                    .map { if (it == pattern) counting else it }
                    .toTypedArray()
            }
        }
        counting = object : PsiTypeTestPattern by pattern {
            override fun getCheckType(): PsiTypeElement? = read(DependencyPath.PATTERNS, pattern.checkType)

            override fun getParent(): PsiElement? = list ?: pattern.parent
        }
        visitor.visitTypeTestPattern(counting)
    }
    return counts
}
