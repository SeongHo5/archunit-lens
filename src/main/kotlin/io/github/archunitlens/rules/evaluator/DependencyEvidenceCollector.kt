package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.JavaRecursiveElementWalkingVisitor
import com.intellij.psi.JavaTokenType
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnnotationMemberValue
import com.intellij.psi.PsiAnnotationMethod
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiCapturedWildcardType
import com.intellij.psi.PsiCaseLabelElementList
import com.intellij.psi.PsiCatchSection
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassOwner
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiDiamondType
import com.intellij.psi.PsiDisjunctionType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiEnumConstantInitializer
import com.intellij.psi.PsiField
import com.intellij.psi.PsiForeachStatement
import com.intellij.psi.PsiInstanceOfExpression
import com.intellij.psi.PsiIntersectionType
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiLocalVariable
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiModifierListOwner
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiPattern
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiResourceExpression
import com.intellij.psi.PsiResourceList
import com.intellij.psi.PsiResourceVariable
import com.intellij.psi.PsiSubstitutor
import com.intellij.psi.PsiSwitchBlock
import com.intellij.psi.PsiSwitchExpression
import com.intellij.psi.PsiSwitchLabelStatementBase
import com.intellij.psi.PsiSwitchStatement
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeElement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiTypeParameterListOwner
import com.intellij.psi.PsiTypeTestPattern
import com.intellij.psi.PsiVariable
import com.intellij.psi.PsiWildcardType
import com.intellij.psi.controlFlow.ControlFlowUtil
import com.intellij.psi.impl.light.LightRecordCanonicalConstructor
import com.intellij.psi.impl.light.LightRecordMethod
import com.intellij.psi.impl.source.tree.JavaElementType
import com.intellij.psi.util.InheritanceUtil
import com.intellij.psi.util.JavaPsiPatternUtil
import com.intellij.psi.util.JavaPsiRecordUtil
import com.intellij.psi.util.MethodSignatureUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiTypesUtil
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import io.github.archunitlens.rules.jvmBinaryName

private const val JAVA_LANG = "java.lang"
private const val AUTO_CLOSEABLE = "java.lang.AutoCloseable"
private const val ITERATOR = "java.util.Iterator"

/**
 * Collects, element by element, the dependencies that ArchUnit 1.4.1 `JavaClassDependencies` reads from class files,
 * and passes each one to [sink].
 *
 * Declarations contribute their inheritance, field, return, parameter, `throws`, and type parameter bound types,
 * raw and with the classes in their type arguments, and the annotations javac keeps in the class file with their
 * member values, defaults included. Code contributes the owner javac records for field accesses, calls, and method
 * and constructor references ([SymbolicAccessOwner]), the class of a constructor call, each only from code that
 * compiles ([ExactCodeAccessEvaluator.constructedClass], [ExactCodeAccessEvaluator.calledMethod],
 * [ExactCodeAccessEvaluator.accessedField]), `instanceof` checks, and class literals, plus the calls javac
 * generates without a written owner: `close()` of try-with-resources, `iterator()` of an enhanced `for`, `ordinal()`
 * of an enum `switch`, the accessors of a record pattern, and the constructor of an anonymous class, which its creation
 * calls and an enum calls for a constant with a body. Members that javac generates without a declaration
 * contribute their types too: the bridge method of a method that overrides a method with another erased signature or
 * of an implementation that a class inherits for an interface it implements, the constructor parameters that an
 * anonymous class takes for its superclass constructor, and the fields in which a local or anonymous class keeps the
 * variables it captures. Anything else that names a type, such as an import, Javadoc, a local variable type, a cast, a
 * type argument in code, or an array creation, leaves no dependency. The type of a `catch` clause, which only ArchUnit
 * 1.5.0 and later read ([CatchClauseDependencies]), comes as [DependencyCategory.CATCH_CLAUSE] for the caller to count
 * or drop by the ArchUnit version.
 *
 * With [generatedAccesses], for rules that count them, the accesses that javac writes without code in the source come as
 * well ([DependencyEvidence.isGenerated]): the superclass constructor call of an implicit `super()` and of an anonymous
 * class or an enum constant body, the write of a field initialized in its declaration, the creation of the constants of
 * an enum and the accesses of its `values()`, and the accesses of a record to the fields of its components. The accesses
 * of an inner, local, or anonymous class to its fields for the enclosing instance and the captured variables, of `assert`
 * to `$assertionsDisabled`, and of a bridge method to the method it calls are not modeled.
 *
 * A dependency of a class on itself is dropped, as ArchUnit does, but an access to itself is kept as
 * [DependencyEvidence.isSelf], since ArchUnit counts it as an access; every target that does not resolve is dropped. An
 * access whose owner is not proven comes once with each class that may be the owner, or without a target when none is
 * known ([DependencyEvidence.isOwnerProven]). The owner of an access is its access target
 * ([DependencyEvidence.isAccessTarget]), and for an array owner the element class and the arrays of fewer dimensions are
 * dependencies of the access too. A local or anonymous class, a class nested in one, and an array of one are targets
 * without a name ([DependencyTarget.name]). Each element is resolved at most once per visit, except that the variable
 * references in a local or anonymous class are read again for its captured variables, from the resolve cache.
 * [isRemoved] tells which code javac removes for a constant condition, so that a captured variable is reported on a read
 * that remains. Without [typeReferences], only access targets are collected, for rules that count nothing else, and of
 * the declarations only what [generatedAccesses] needs is read: the superclass, the constructors, and which fields have
 * an initializer, but no annotation, `instanceof` check, class literal, or `catch` clause.
 *
 * An element is resolved only when a rule may select the class whose class file holds its dependencies ([isOriginSelected],
 * with `null` for the `package-info` class), so a class that no rule selects costs no lookup.
 */
internal class DependencyEvidenceCollector(
    private val sink: (DependencyEvidence) -> Unit,
    private val isRemoved: (PsiElement) -> Boolean = { false },
    private val isOriginSelected: (PsiClass?) -> Boolean = { true },
    private val typeReferences: Boolean = true,
    private val generatedAccesses: Boolean = false,
) : JavaElementVisitor() {
    private val originNames = HashMap<PsiClass, String?>()

    override fun visitClass(aClass: PsiClass) {
        if (aClass is PsiTypeParameter) return
        val isSelected = isOriginSelected(aClass)
        if (generatedAccesses && isSelected) generatedClassAccesses(aClass)
        if (aClass is PsiEnumConstantInitializer) {
            // The static initializer of the enum, not the body, creates the constant through the constructor of its body and
            // stores it in the field of the enum.
            val constant = aClass.enumConstant
            constant.containingClass?.takeIf(isOriginSelected)?.let { enumClass ->
                if (generatedAccesses) generated(enumClass, classTarget(enumClass), DependencyCategory.FIELD_ACCESS, constant.nameIdentifier)
                classTarget(aClass)?.let { emit(enumClass, it, DependencyCategory.CONSTRUCTOR_CALL, constant.nameIdentifier, isAccessTarget = true) }
            }
        }
        if (!typeReferences || !isSelected) return
        when (aClass) {
            // An enum constant body extends its enum; the base reference is not in the source.
            is PsiEnumConstantInitializer -> aClass.lBrace?.let { anchor ->
                classTarget(aClass.baseClassType.resolve())?.let { emit(aClass, it, DependencyCategory.INHERITANCE, anchor) }
            }
            is PsiAnonymousClass -> {
                referencedType(aClass, aClass.baseClassReference, DependencyCategory.INHERITANCE)
                anonymousConstructorParameters(aClass)
            }
            else -> {
                aClass.extendsList?.referenceElements?.forEach { referencedType(aClass, it, DependencyCategory.INHERITANCE) }
                aClass.implementsList?.referenceElements?.forEach { referencedType(aClass, it, DependencyCategory.INHERITANCE) }
                inheritedBridgeMethods(aClass)
            }
        }
        typeParameterBounds(aClass, aClass)
        annotations(aClass, aClass)
        capturedVariables(aClass)
    }

    override fun visitField(field: PsiField) {
        val origin = field.containingClass?.takeIf(isOriginSelected) ?: return
        if (generatedAccesses) generatedFieldAccess(origin, field)
        if (!typeReferences) return
        if (field !is PsiEnumConstant) declaredType(origin, field.typeElement, field.type, DependencyCategory.FIELD_TYPE)
        annotations(origin, field)
    }

    override fun visitRecordComponent(component: PsiRecordComponent) {
        val origin = component.containingClass?.takeIf(isOriginSelected) ?: return
        if (generatedAccesses) generatedComponentAccess(origin, component)
        if (!typeReferences) return
        declaredType(origin, component.typeElement, component.type, DependencyCategory.FIELD_TYPE)
        annotations(origin, component)
    }

    override fun visitMethod(method: PsiMethod) {
        val origin = method.containingClass?.takeIf(isOriginSelected) ?: return
        if (generatedAccesses && method.isConstructor) {
            generated(origin, classTarget(ExactCodeAccessEvaluator.implicitSuperClass(method)), DependencyCategory.CONSTRUCTOR_CALL, method.nameIdentifier)
        }
        if (!typeReferences) return
        method.returnType?.let { declaredType(origin, method.returnTypeElement, it, DependencyCategory.RETURN_TYPE) }
        method.parameterList.parameters.forEach { parameter ->
            declaredType(origin, parameter.typeElement, parameter.type, DependencyCategory.PARAMETER_TYPE)
            annotations(origin, parameter)
        }
        val thrownTypes = method.throwsList.referencedTypes
        method.throwsList.referenceElements.forEachIndexed { index, reference ->
            thrownTypes.getOrNull(index)?.let { type ->
                erasedTargets(type).forEach { emit(origin, it, DependencyCategory.THROWS_CLAUSE, reference) }
            }
        }
        typeParameterBounds(origin, method)
        annotations(origin, method)
        bridgeMethods(origin, method)
    }

    override fun visitPackageStatement(statement: PsiPackageStatement) {
        if (!typeReferences || !PackageInfoFacts.isCompiledToClass(statement) || !isOriginSelected(null)) return
        val annotations = statement.annotationList?.annotations.orEmpty()
        annotations.forEach { annotation ->
            val type = annotation.resolveAnnotationType() ?: return@forEach
            // A repeated annotation is recorded as its container, which is not modeled here.
            if (annotations.count { it.qualifiedName == type.qualifiedName } > 1) return@forEach
            if (DeclarationAnnotationFacts.isRetainedInClassFile(type) != true) return@forEach
            val anchor = annotation.nameReferenceElement ?: annotation
            classTarget(type)?.let { emit(null, it, DependencyCategory.ANNOTATION, anchor) }
            memberValues(null, annotation, anchor, fixedAnchor = null, HashSet())
        }
    }

    override fun visitReferenceExpression(expression: PsiReferenceExpression) {
        if (expression.parent is PsiMethodCallExpression || expression.isInAnnotationValue() || expression.isCaseLabelOrAnnotationValue()) return
        val origin = expression.selectedOrigin() ?: return
        val field = ExactCodeAccessEvaluator.accessedField(expression) ?: return
        if (expression.isInlinedConstantRead(field) || PsiUtil.isArrayClass(field.containingClass)) return
        access(origin, SymbolicAccessOwner.of(expression, field), DependencyCategory.FIELD_ACCESS, expression.referenceNameElement ?: expression)
    }

    override fun visitMethodReferenceExpression(expression: PsiMethodReferenceExpression) {
        val origin = expression.selectedOrigin() ?: return
        val member = expression.resolve() as? PsiMember
        val owner = SymbolicAccessOwner.of(expression, member)
        // javac compiles an array constructor reference into a lambda that creates the array, which is no access.
        if (expression.isConstructor && (owner is SymbolicOwner.Array || owner is SymbolicOwner.UnnamedArray)) return
        // A reference that does not resolve is no access to an unknown owner.
        if (owner == SymbolicOwner.Unknown && (expression.isConstructor || member == null)) return
        val category = if (expression.isConstructor) DependencyCategory.CONSTRUCTOR_REFERENCE else DependencyCategory.METHOD_REFERENCE
        access(origin, owner, category, expression.referenceNameElement ?: expression)
    }

    override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
        val origin = expression.selectedOrigin() ?: return
        val referenceName = expression.methodExpression.referenceName
        val anchor = expression.methodExpression.referenceNameElement ?: expression.methodExpression
        if (referenceName == "this" || referenceName == "super") {
            val constructedClass = ExactCodeAccessEvaluator.constructedClass(expression) ?: return
            classTarget(constructedClass)?.let { emit(origin, it, DependencyCategory.CONSTRUCTOR_CALL, anchor, isAccessTarget = true) }
            return
        }
        val method = ExactCodeAccessEvaluator.calledMethod(expression) ?: return
        access(origin, SymbolicAccessOwner.of(expression.methodExpression, method), DependencyCategory.METHOD_CALL, anchor)
    }

    override fun visitNewExpression(expression: PsiNewExpression) {
        // An array creation is no access.
        if (expression.isArrayCreation) return
        val origin = expression.selectedOrigin() ?: return
        // An anonymous class is created through its own constructor.
        expression.anonymousClass?.let { anonymousClass ->
            val anchor = expression.node.findChildByType(JavaTokenType.NEW_KEYWORD)?.psi ?: return
            classTarget(anonymousClass)?.let { emit(origin, it, DependencyCategory.CONSTRUCTOR_CALL, anchor, isAccessTarget = true) }
            return
        }
        val reference = expression.classReference ?: return
        val createdClass = ExactCodeAccessEvaluator.constructedClass(expression) ?: return
        classTarget(createdClass)?.let {
            emit(origin, it, DependencyCategory.CONSTRUCTOR_CALL, reference.referenceNameElement ?: reference, isAccessTarget = true)
        }
    }

    override fun visitInstanceOfExpression(expression: PsiInstanceOfExpression) {
        if (!typeReferences) return
        // A record pattern reports its check together with its accessor calls.
        val typeElement = expression.checkType ?: (expression.pattern as? PsiTypeTestPattern)?.checkType ?: return
        typeCheck(expression, typeElement)
    }

    override fun visitClassObjectAccessExpression(expression: PsiClassObjectAccessExpression) {
        if (!typeReferences || expression.isInAnnotationValue()) return
        val origin = expression.selectedOrigin() ?: return
        val operand = expression.operand
        // A primitive literal such as int.class reads a field of its java.lang wrapper class.
        if (operand.type is PsiPrimitiveType) return
        erasedTargets(operand.type).forEach {
            emit(origin, it, DependencyCategory.CLASS_LITERAL, operand.innermostComponentReferenceElement ?: operand)
        }
    }

    /** try-with-resources calls `close()` on the static type of each resource, or on `AutoCloseable` after a cast. */
    override fun visitResourceList(resourceList: PsiResourceList) {
        val origin = resourceList.selectedOrigin() ?: return
        resourceList.forEach { resource ->
            val (type, anchor) = when (resource) {
                is PsiResourceVariable -> resource.type to (resource.nameIdentifier ?: resource)
                is PsiResourceExpression -> resource.expression.type to resource.expression
                else -> return@forEach
            }
            val resourceClass = type?.let { PsiUtil.resolveClassInClassTypeOnly(TypeConversionUtil.erasure(it)) } ?: return@forEach
            val target = if (InheritanceUtil.isInheritor(resourceClass, AUTO_CLOSEABLE)) {
                classTarget(resourceClass)
            } else {
                DependencyTarget(AUTO_CLOSEABLE, JAVA_LANG)
            }
            target?.let { emit(origin, it, DependencyCategory.METHOD_CALL, anchor, isAccessTarget = true) }
        }
    }

    /**
     * An enhanced `for` over an `Iterable` calls `iterator()` on the erased type of the iterated value, or on `Iterable`
     * after a cast, and `hasNext()` and `next()` on `Iterator`. One over an array makes no call.
     */
    override fun visitForeachStatement(statement: PsiForeachStatement) {
        val origin = statement.selectedOrigin() ?: return
        val iteratedValue = statement.iteratedValue ?: return
        val type = iteratedValue.type?.let(TypeConversionUtil::erasure) ?: return
        if (type is PsiArrayType) return
        val iterableClass = PsiUtil.resolveClassInClassTypeOnly(type) ?: return
        val iterable = if (InheritanceUtil.isInheritor(iterableClass, CommonClassNames.JAVA_LANG_ITERABLE)) {
            classTarget(iterableClass)
        } else {
            DependencyTarget(CommonClassNames.JAVA_LANG_ITERABLE, JAVA_LANG)
        }
        iterable?.let { emit(origin, it, DependencyCategory.METHOD_CALL, iteratedValue, isAccessTarget = true) }
        emit(origin, DependencyTarget(ITERATOR, "java.util"), DependencyCategory.METHOD_CALL, iteratedValue, isAccessTarget = true)
    }

    override fun visitCatchSection(section: PsiCatchSection) {
        if (!typeReferences) return
        val origin = section.selectedOrigin() ?: return
        val caught = CatchClauseDependencies.caughtClasses(section).ifEmpty { return }
        caught.forEach { (caughtClass, anchor) -> classTarget(caughtClass)?.let { emit(origin, it, DependencyCategory.CATCH_CLAUSE, anchor) } }
    }

    override fun visitSwitchStatement(statement: PsiSwitchStatement) = enumSwitch(statement)

    override fun visitSwitchExpression(expression: PsiSwitchExpression) = enumSwitch(expression)

    /**
     * A record pattern in `instanceof` or nested in another record pattern checks the value with `instanceof`; a
     * top-level one in a `switch` is matched by an `invokedynamic` instead. Either calls the accessor of each
     * component on the record type.
     */
    override fun visitPattern(pattern: PsiPattern) {
        if (!pattern.isRecordPattern()) return
        val checks = typeReferences && (pattern.parent is PsiInstanceOfExpression || (pattern.isRecordComponentPattern() && !pattern.isInMergedSwitchCase()))
        val calls = pattern.recordComponentPatterns().isNotEmpty()
        if (!checks && !calls) return
        val origin = pattern.selectedOrigin() ?: return
        val typeElement = JavaPsiPatternUtil.getPatternTypeElement(pattern) ?: return
        val anchor = typeElement.innermostComponentReferenceElement ?: typeElement
        val targets = erasedTargets(typeElement.type)
        if (checks) targets.forEach { emit(origin, it, DependencyCategory.INSTANCEOF_CHECK, anchor) }
        if (calls) targets.forEach { emit(origin, it, DependencyCategory.METHOD_CALL, anchor, isAccessTarget = true) }
    }

    /** A nested type pattern checks the component value with `instanceof` unless it matches every value of the component type. */
    override fun visitTypeTestPattern(pattern: PsiTypeTestPattern) {
        if (!typeReferences || !pattern.isRecordComponentPattern() || pattern.isInMergedSwitchCase() || pattern.selectedOrigin() == null) return
        val typeElement = pattern.checkType ?: return
        val patternType = typeElement.type
        if (patternType is PsiPrimitiveType) return
        val componentType = JavaPsiPatternUtil.getDeconstructedImplicitPatternType(pattern) ?: return
        if (TypeConversionUtil.isAssignable(TypeConversionUtil.erasure(patternType), TypeConversionUtil.erasure(componentType))) return
        typeCheck(pattern, typeElement)
    }

    /**
     * javac reads `ordinal()` of the selector for a `switch` on an enum whose labels are all enum constants, if any,
     * through a switch map in a synthetic class. A `null` or pattern label, or a selector whose type is a type
     * variable bounded by the enum, makes it a pattern `switch`, which passes the selector to an `invokedynamic`
     * instead.
     *
     * The switch map class (`Outer$1`, numbered after the anonymous classes of the top-level class `Outer`) calls
     * `values()` and `ordinal()` of the enum as well. It has no source of its own and resides in the package of the
     * class that holds the `switch`, so the warning on the selector stands for both classes, and its call is marked as
     * [DependencyEvidence.isInSwitchMapClass] for a rule that tells the two apart by name.
     */
    private fun enumSwitch(block: PsiSwitchBlock) {
        val origin = block.selectedOrigin() ?: return
        val selector = block.expression ?: return
        val enumClass = (selector.type as? PsiClassType)?.resolve()?.takeIf { it.isEnum } ?: return
        val labels = block.body?.statements.orEmpty()
            .filterIsInstance<PsiSwitchLabelStatementBase>()
            .flatMap { it.caseLabelElementList?.elements.orEmpty().asList() }
        if (labels.any { it !is PsiReferenceExpression }) return
        val target = classTarget(enumClass) ?: return
        emit(origin, target, DependencyCategory.METHOD_CALL, selector, isAccessTarget = true)
        emit(origin, target, DependencyCategory.METHOD_CALL, selector, isAccessTarget = true, isInSwitchMapClass = true)
    }

    /**
     * The accesses javac writes for the class [aClass] itself: the call of the superclass constructor in a constructor
     * without a declaration ([ExactCodeAccessEvaluator.generatedConstructorSuperClass],
     * [ExactCodeAccessEvaluator.anonymousSuperClass]), and for an enum the field that keeps its constants (`$VALUES`),
     * which `values()` reads and clones, so that the array type of the enum is accessed too.
     */
    private fun generatedClassAccesses(aClass: PsiClass) {
        if (aClass is PsiAnonymousClass) {
            val superClass = classTarget(ExactCodeAccessEvaluator.anonymousSuperClass(aClass))
            generated(aClass, superClass, DependencyCategory.CONSTRUCTOR_CALL, ImplicitMembers.anonymousClassAnchor(aClass))
            return
        }
        val anchor = aClass.nameIdentifier
        generated(aClass, classTarget(ExactCodeAccessEvaluator.generatedConstructorSuperClass(aClass)), DependencyCategory.CONSTRUCTOR_CALL, anchor)
        if (!aClass.isEnum) return
        val target = classTarget(aClass) ?: return
        generated(aClass, target, DependencyCategory.FIELD_ACCESS, anchor)
        generated(aClass, target.arrayOf(dimensions = 1), DependencyCategory.METHOD_CALL, anchor)
    }

    /**
     * The accesses of [origin] to itself that javac writes into its constructors or its static initializer for the
     * declaration of [field]: the creation of an enum constant without a body, and the write of a field with an
     * initializer, except of a `static` constant variable, which the class file holds as a constant.
     */
    private fun generatedFieldAccess(
        origin: PsiClass,
        field: PsiField,
    ) {
        val category = when {
            field is PsiEnumConstant -> DependencyCategory.CONSTRUCTOR_CALL.takeIf { field.initializingClass == null }
            !field.hasInitializer() -> null
            field.hasModifierProperty(PsiModifier.STATIC) && field.isConstantVariable() -> null
            else -> DependencyCategory.FIELD_ACCESS
        } ?: return
        generated(origin, classTarget(origin), category, field.nameIdentifier)
    }

    /**
     * The accesses of the record [origin] to the field of [component] that javac writes: the write in an implicit or
     * compact canonical constructor, and the read in an implicit accessor.
     */
    private fun generatedComponentAccess(
        origin: PsiClass,
        component: PsiRecordComponent,
    ) {
        val isWritten = origin.constructors.any { it is LightRecordCanonicalConstructor || JavaPsiRecordUtil.isCompactConstructor(it) }
        if (!isWritten && origin.findMethodsByName(component.name, false).none { it is LightRecordMethod }) return
        generated(origin, classTarget(origin), DependencyCategory.FIELD_ACCESS, component.nameIdentifier)
    }

    private fun generated(
        origin: PsiClass,
        target: DependencyTarget?,
        category: DependencyCategory,
        anchor: PsiElement?,
    ) {
        if (target != null && anchor != null) emit(origin, target, category, anchor, isAccessTarget = true, isGenerated = true)
    }

    /**
     * The bridge methods javac (`TransTypes.addBridgeIfNeeded`) writes into the class of [method]: one for every
     * method that [method] overrides, directly or further up, whose erased parameter or return types differ from
     * those of [method]. A bridge takes the erased parameter types, returns the erased return type, and throws the
     * erased exception types of the overridden method as it is declared, so a type parameter becomes its bound; its
     * call of [method] has the class itself as owner. The dependencies are reported on the name of [method]. A
     * signature with a type that does not resolve gives no bridge.
     */
    private fun bridgeMethods(origin: PsiClass, method: PsiMethod) {
        if (method.isConstructor || method.hasModifierProperty(PsiModifier.STATIC) || method.hasModifierProperty(PsiModifier.PRIVATE)) return
        // Without a written supertype, a class overrides only methods of Object, Enum, or Record, none of them generic.
        if (origin !is PsiAnonymousClass && origin.extendsList?.referenceElements.isNullOrEmpty() && origin.implementsList?.referenceElements.isNullOrEmpty()) return
        val anchor = method.nameIdentifier ?: return
        val overriddenMethods = overriddenMethods(method).ifEmpty { return }
        val descriptors = hashSetOf(method.erasedDescriptor() ?: return)
        overriddenMethods.forEach { overridden ->
            if (descriptors.add(overridden.erasedDescriptor() ?: return@forEach)) bridgeSignature(origin, overridden, anchor)
        }
    }

    /**
     * The bridge methods javac (`TransTypes.addBridgeIfNeeded`) writes into the class [aClass] for a method of an
     * interface that a superclass of [aClass] implements for it, as in `class C extends Base implements Sink<Thing>`
     * where `Base` declares `accept(Thing)` and does not implement `Sink`. The implementation is the first method of the
     * superclass chain that overrides the interface method in [aClass], as javac's `implementation` finds it; a bridge
     * takes the erased types of the interface method as declared when they differ from those of the implementation.
     *
     * javac writes no bridge where a method with the same erased signature already exists in [aClass] or its superclass
     * chain, declared or written by javac for that superclass. A superclass can only have such a method, declared or
     * a bridge, when the superclass or one of its supertypes declares a method with the erased signature of the bridge,
     * so any such method, one in [aClass], and an implementation that is abstract or not public give no bridge. The
     * dependencies are reported on the name of [aClass].
     */
    private fun inheritedBridgeMethods(aClass: PsiClass) {
        if (aClass.isInterface || aClass.extendsList?.referenceElements.isNullOrEmpty() || aClass.implementsList?.referenceElements.isNullOrEmpty()) return
        val anchor = aClass.nameIdentifier ?: return
        val superClass = aClass.superClass ?: return
        // One bridge per name and erased descriptor: bridges of methods with other names can differ in their throws clauses.
        val bridges = HashSet<Pair<String, List<String>>>()
        aClass.allMethods.forEach { method ->
            val owner = method.containingClass?.takeIf { it.isInterface } ?: return@forEach
            if (method.hasModifierProperty(PsiModifier.STATIC) || method.hasModifierProperty(PsiModifier.PRIVATE)) return@forEach
            // A superclass that implements the interface already holds the bridge or a method with its signature.
            if (superClass.isInheritor(owner, true)) return@forEach
            val implementation = inheritedImplementation(aClass, method) ?: return@forEach
            val descriptor = method.erasedDescriptor() ?: return@forEach
            if (descriptor == (implementation.erasedDescriptor() ?: return@forEach) || !bridges.add(method.name to descriptor)) return@forEach
            val sameName = aClass.findMethodsByName(method.name, false).asSequence() + superClass.findMethodsByName(method.name, true).asSequence()
            // A method whose erased signature does not resolve might be the same; javac would then write no bridge.
            if (sameName.any { candidate -> candidate.erasedDescriptor()?.equals(descriptor) ?: true }) return@forEach
            bridgeSignature(aClass, method, anchor)
        }
    }

    /** A bridge method takes, returns, and throws the erased types of [bridged] as declared. */
    private fun bridgeSignature(
        origin: PsiClass,
        bridged: PsiMethod,
        anchor: PsiElement,
    ) {
        bridged.parameterList.parameters.forEach { parameter ->
            erasedTargets(parameter.type).forEach { emit(origin, it, DependencyCategory.PARAMETER_TYPE, anchor) }
        }
        bridged.returnType?.let { type -> erasedTargets(type).forEach { emit(origin, it, DependencyCategory.RETURN_TYPE, anchor) } }
        bridged.throwsList.referencedTypes.forEach { type ->
            erasedTargets(type).forEach { emit(origin, it, DependencyCategory.THROWS_CLAUSE, anchor) }
        }
    }

    /**
     * The parameter types of the constructor that javac (`TypeEnter.AnonClassConstructorHelper`) generates for the
     * anonymous class [aClass], other than its own enclosing instance and its captured variables ([capturedVariables]):
     * the type of the qualifier of `outer.new Inner(args) { }`, and the parameter types of the superclass constructor
     * that the arguments select, as members of the base type. A type argument of the base type replaces its type
     * variable, any other type variable becomes its bound, and the types are erased; a parameter whose type depends on
     * type arguments that a diamond infers gives nothing. Reported only for a creation that compiles
     * ([ExactCodeAccessEvaluator.resolveAnonymousSuperCall]), on the base type reference. The enclosing instance of the
     * anonymous class is the class around it, and its checked exceptions are not modeled.
     */
    private fun anonymousConstructorParameters(aClass: PsiAnonymousClass) {
        ExactCodeAccessEvaluator.resolveAnonymousSuperCall(aClass) ?: return
        val creation = aClass.parent as? PsiNewExpression ?: return
        val anchor = ImplicitMembers.anonymousClassAnchor(aClass) ?: return
        creation.qualifier?.type?.let { type -> provenErasedTargets(type).forEach { emit(aClass, it, DependencyCategory.PARAMETER_TYPE, anchor) } }
        val constructor = creation.resolveConstructor()?.takeIf { it.containingClass?.constructors?.isNotEmpty() == true } ?: return
        val baseClass = constructor.containingClass ?: return
        val baseType = aClass.baseClassType
        val inferredTypeParameters = if (aClass.baseClassReference.parameterList?.typeParameterElements?.any { it.type is PsiDiamondType } == true) {
            PsiUtil.typeParametersIterable(baseClass).toHashSet()
        } else {
            emptySet()
        }
        val substitutor = if (baseType.isRaw) PsiSubstitutor.EMPTY else baseType.resolveGenerics().substitutor
        constructor.parameterList.parameters.forEach { parameter ->
            if (inferredTypeParameters.isNotEmpty() && PsiTypesUtil.mentionsTypeParameters(parameter.type, inferredTypeParameters)) return@forEach
            val type = substitutor.substitute(parameter.type) ?: return@forEach
            provenErasedTargets(type).forEach { emit(aClass, it, DependencyCategory.PARAMETER_TYPE, anchor) }
        }
    }

    /**
     * The variables that javac (`Lower.FreeVarCollector`) captures in the local or anonymous class [aClass], each in a
     * synthetic field `val$name` of its erased type that its constructors take as a parameter: every local variable or
     * parameter, other than a constant variable, that code inside [aClass], nested classes and lambdas included, reads,
     * and that is declared outside [aClass] in the code of the class around it, so that no other class lies between the
     * declaration and [aClass]. The arguments of `new Base(args) { }` are code of the class around the anonymous class.
     *
     * Each variable is reported once, as a field type, on its first read in the code of [aClass] itself that javac does
     * not remove for a constant condition ([isRemoved]), or on the class name or the base type reference when only a
     * nested class or removed code reads it: javac captures a variable that only removed code reads as well. A class nested in [aClass] that reads
     * the variable reads it from [aClass] up to javac 21 and captures it as well in javac 25; it is not reported. A
     * capture that only the creation of another local class causes is not reported either.
     */
    private fun capturedVariables(aClass: PsiClass) {
        if (!PsiUtil.isLocalOrAnonymousClass(aClass) || aClass is PsiEnumConstantInitializer) return
        // A local record, enum, or interface is static and captures nothing.
        if (aClass.isInterface || aClass.isEnum || aClass.isRecord) return
        val classOrigin = aClass.codeOrigin() ?: return
        // Each captured variable with its first read in the code of aClass itself, if any.
        val captured = LinkedHashMap<PsiVariable, PsiElement?>()
        val notCaptured = HashSet<PsiVariable>()
        aClass.accept(
            object : JavaRecursiveElementWalkingVisitor() {
                override fun visitReferenceExpression(expression: PsiReferenceExpression) {
                    super.visitReferenceExpression(expression)
                    if (expression.isQualified || expression.parent is PsiMethodCallExpression) return
                    val variable = expression.resolve() as? PsiVariable ?: return
                    if ((variable !is PsiLocalVariable && variable !is PsiParameter) || variable in notCaptured) return
                    // The arguments of an anonymous class creation, its own included, are code of the class around it.
                    val readingClass = expression.codeOrigin()?.takeIf { it.isInsideCodeOf(aClass) } ?: return
                    if (variable !in captured) {
                        if (PsiTreeUtil.isAncestor(aClass, variable, true) || variable.codeOrigin() != classOrigin || !variable.isCapturable()) {
                            notCaptured += variable
                            return
                        }
                        captured[variable] = null
                    }
                    if (captured[variable] == null && readingClass == aClass && !isRemoved(expression)) captured[variable] = expression
                }
            },
        )
        if (captured.isEmpty()) return
        val classAnchor = if (aClass is PsiAnonymousClass) ImplicitMembers.anonymousClassAnchor(aClass) else aClass.nameIdentifier
        captured.forEach { (variable, read) ->
            val anchor = read ?: classAnchor ?: return@forEach
            provenErasedTargets(variable.type).forEach { emit(aClass, it, DependencyCategory.FIELD_TYPE, anchor) }
        }
    }

    private fun typeCheck(context: PsiElement, typeElement: PsiTypeElement) {
        val origin = context.selectedOrigin() ?: return
        val anchor = typeElement.innermostComponentReferenceElement ?: typeElement
        erasedTargets(typeElement.type).forEach { emit(origin, it, DependencyCategory.INSTANCEOF_CHECK, anchor) }
    }

    /** The erased type of a declaration, as the descriptor holds it, and the classes in its type arguments. */
    private fun declaredType(
        origin: PsiClass,
        typeElement: PsiTypeElement?,
        type: PsiType,
        category: DependencyCategory,
    ) {
        val reference = typeElement?.innermostComponentReferenceElement
        val anchor = reference ?: typeElement ?: return
        erasedTargets(type).forEach { emit(origin, it, category, anchor) }
        if (type is PsiClassType && reference != null) typeArguments(origin, reference, category)
    }

    private fun typeParameterBounds(origin: PsiClass, owner: PsiTypeParameterListOwner) {
        owner.typeParameters.forEach { parameter ->
            parameter.extendsList.referenceElements.forEach { referencedType(origin, it, DependencyCategory.TYPE_PARAMETER_BOUND) }
        }
    }

    /** The class [reference] names and the classes in its type arguments; a type variable contributes nothing. */
    private fun referencedType(
        origin: PsiClass,
        reference: PsiJavaCodeReferenceElement,
        category: DependencyCategory,
    ) {
        val referencedClass = reference.resolve() as? PsiClass ?: return
        if (referencedClass is PsiTypeParameter) return
        classTarget(referencedClass)?.let { emit(origin, it, category, reference) }
        typeArguments(origin, reference, category)
    }

    /**
     * The classes in the type arguments of [reference], read like ArchUnit's `dependenciesOfType`: a wildcard
     * contributes its bound, and an array of a parameterized type or of a type variable contributes nothing.
     */
    private fun typeArguments(
        origin: PsiClass,
        reference: PsiJavaCodeReferenceElement,
        category: DependencyCategory,
    ) {
        reference.parameterList?.typeParameterElements?.forEach { typeArgument(origin, it, category) }
    }

    private fun typeArgument(
        origin: PsiClass,
        element: PsiTypeElement,
        category: DependencyCategory,
    ) {
        when (val type = element.type) {
            is PsiWildcardType -> PsiTreeUtil.getChildOfType(element, PsiTypeElement::class.java)?.let { typeArgument(origin, it, category) }
            is PsiArrayType -> {
                val component = type.deepComponentType
                val elementTarget = when (component) {
                    is PsiPrimitiveType -> null
                    // ArchUnit reads an array of a parameterized type or of a type variable as a generic array, which is no dependency.
                    is PsiClassType -> component.takeIf { it.parameterCount == 0 }?.resolve()?.takeUnless { it is PsiTypeParameter }?.let(::classTarget) ?: return
                    else -> return
                }
                val anchor = element.innermostComponentReferenceElement ?: element
                arrayTargets(elementTarget, component, type.arrayDimensions).forEach { emit(origin, it, category, anchor) }
            }
            is PsiClassType -> element.innermostComponentReferenceElement?.let { referencedType(origin, it, category) }
            else -> Unit
        }
    }

    /** The declaration annotations javac keeps in the class file, with the classes their member values name. */
    private fun annotations(
        origin: PsiClass,
        owner: PsiModifierListOwner,
    ) {
        DeclarationAnnotationFacts.of(owner).forEach { entry ->
            if (entry !is DeclarationAnnotation.Stored) return@forEach
            val recordedType = classTarget(entry.type)
            entry.sources.forEach { source ->
                val anchor = source.nameReferenceElement ?: source
                recordedType?.let { emit(origin, it, DependencyCategory.ANNOTATION, anchor) }
                // A repeated annotation is recorded as its container, whose value holds the repeated annotations and
                // whose other members keep their defaults.
                if (entry.sources.size > 1) {
                    classTarget(source.resolveAnnotationType())?.let { emit(origin, it, DependencyCategory.ANNOTATION_MEMBER, anchor) }
                    val entered = listOfNotNull(entry.type.qualifiedName).toHashSet()
                    defaultValues(origin, entry.type, explicitMembers = setOf(PsiAnnotation.DEFAULT_REFERENCED_METHOD_NAME), anchor, entered)
                }
                memberValues(origin, source, anchor, fixedAnchor = null, HashSet())
            }
        }
    }

    /**
     * The classes the member values of [annotation] name, including the defaults of members it does not set, which
     * ArchUnit reads from the annotation type. [fixedAnchor] replaces every anchor for values written in another file.
     * [entered] holds the qualified names of the annotation types whose values this traversal is reading, so that an
     * annotation type that names itself in a default, directly or through another one, which javac rejects but the
     * editor shows, ends the traversal. The defaults of an annotation type without a qualified name are not read.
     */
    private fun memberValues(
        origin: PsiClass?,
        annotation: PsiAnnotation,
        annotationAnchor: PsiElement,
        fixedAnchor: PsiElement?,
        entered: MutableSet<String>,
    ) {
        val annotationType = annotation.resolveAnnotationType()
        val typeName = annotationType?.qualifiedName
        if (typeName != null && !entered.add(typeName)) return
        val explicitMembers = HashSet<String>()
        annotation.parameterList.attributes.forEach { pair ->
            explicitMembers += pair.attributeName
            memberValue(origin, pair.value, fixedAnchor, entered)
        }
        if (annotationType != null && typeName != null) {
            defaultValues(origin, annotationType, explicitMembers, fixedAnchor ?: annotationAnchor, entered)
            entered -= typeName
        }
    }

    private fun defaultValues(
        origin: PsiClass?,
        annotationType: PsiClass,
        explicitMembers: Set<String>,
        anchor: PsiElement,
        entered: MutableSet<String>,
    ) {
        annotationType.methods.forEach { method ->
            if (method !is PsiAnnotationMethod || method.name in explicitMembers) return@forEach
            memberValue(origin, method.defaultValue, anchor, entered)
        }
    }

    private fun memberValue(
        origin: PsiClass?,
        value: PsiAnnotationMemberValue?,
        fixedAnchor: PsiElement?,
        entered: MutableSet<String>,
    ) {
        when (value) {
            is PsiClassObjectAccessExpression -> erasedTargets(value.operand.type).forEach {
                emit(origin, it, DependencyCategory.ANNOTATION_MEMBER, fixedAnchor ?: value.operand.innermostComponentReferenceElement ?: value)
            }
            is PsiReferenceExpression -> (value.resolve() as? PsiEnumConstant)?.containingClass?.let(::classTarget)?.let {
                emit(origin, it, DependencyCategory.ANNOTATION_MEMBER, fixedAnchor ?: value)
            }
            is PsiAnnotation -> {
                val anchor = fixedAnchor ?: value.nameReferenceElement ?: value
                classTarget(value.resolveAnnotationType())?.let { emit(origin, it, DependencyCategory.ANNOTATION_MEMBER, anchor) }
                memberValues(origin, value, anchor, fixedAnchor, entered)
            }
            is PsiArrayInitializerMemberValue -> value.initializers.forEach { memberValue(origin, it, fixedAnchor, entered) }
            else -> Unit
        }
    }

    /**
     * Collects an access of [origin] to a member of [owner]: the owner is its access target, and for an array owner the
     * element class, unless it is primitive, and the arrays of fewer dimensions are dependencies of the access as well,
     * as ArchUnit reads them (`Dependency.tryCreateFromAccess`). Every candidate of an owner that is not proven comes as
     * an access target of its own, and an unknown owner as an access without a target.
     */
    private fun access(
        origin: PsiClass,
        owner: SymbolicOwner,
        category: DependencyCategory,
        anchor: PsiElement,
    ) {
        when (owner) {
            is SymbolicOwner.Type, is SymbolicOwner.Unnamed -> ownerTarget(owner)?.let { emit(origin, it, category, anchor, isAccessTarget = true) }
            is SymbolicOwner.Array -> {
                val packageName = if (owner.primitiveElement) JAVA_LANG else owner.elementTypeName.substringBeforeLast('.', "")
                arrayAccess(origin, DependencyTarget(owner.elementTypeName, packageName), owner.primitiveElement, owner.dimensions, category, anchor)
            }
            is SymbolicOwner.UnnamedArray -> classTarget(owner.elementDeclaration)?.let {
                arrayAccess(origin, it, primitiveElement = false, owner.dimensions, category, anchor)
            }
            is SymbolicOwner.OneOf -> owner.candidates.forEach { emit(origin, ownerTarget(it), category, anchor, isAccessTarget = true, isOwnerProven = false) }
            SymbolicOwner.Unknown -> emit(origin, null, category, anchor, isAccessTarget = true, isOwnerProven = false)
        }
    }

    private fun arrayAccess(
        origin: PsiClass,
        element: DependencyTarget,
        primitiveElement: Boolean,
        dimensions: Int,
        category: DependencyCategory,
        anchor: PsiElement,
    ) {
        if (!primitiveElement) emit(origin, element, category, anchor)
        (dimensions downTo 1).forEach { emit(origin, element.arrayOf(it), category, anchor, isAccessTarget = it == dimensions) }
    }

    private fun ownerTarget(owner: SymbolicOwner): DependencyTarget? = when (owner) {
        is SymbolicOwner.Type -> DependencyTarget(owner.binaryName, owner.binaryName.substringBeforeLast('.', ""))
        is SymbolicOwner.Unnamed -> classTarget(owner.declaration)
        is SymbolicOwner.Array, is SymbolicOwner.UnnamedArray, is SymbolicOwner.OneOf, SymbolicOwner.Unknown -> null
    }

    private fun emit(
        origin: PsiClass?,
        target: DependencyTarget?,
        category: DependencyCategory,
        anchor: PsiElement,
        isAccessTarget: Boolean = false,
        isGenerated: Boolean = false,
        isOwnerProven: Boolean = true,
        isInSwitchMapClass: Boolean = false,
    ) {
        if (!isAccessTarget && !typeReferences) return
        val isSelf = !isInSwitchMapClass && origin != null && target != null && origin.isClassOf(target)
        // ArchUnit reads no dependency of a class on itself, but counts an access to itself.
        if (isSelf && !isAccessTarget) return
        sink(DependencyEvidence(origin, target, category, anchor, isAccessTarget, isSelf, isGenerated, isOwnerProven, isInSwitchMapClass))
    }

    /** The class whose code holds this element ([codeOrigin]), unless no rule selects it. */
    private fun PsiElement.selectedOrigin(): PsiClass? = codeOrigin()?.takeIf(isOriginSelected)

    /** Whether [target] is this class: by its name, or for a class without a name by its declaration. */
    private fun PsiClass.isClassOf(target: DependencyTarget): Boolean = if (target.name == null) {
        target.declaration == this && target.arrayDimensions == 0
    } else {
        target.name == originNames.getOrPut(this) { jvmBinaryName }
    }
}

/**
 * The class whose code holds [this], as javac compiles it: the innermost class around it, where a nested, local, or
 * anonymous class is a class of its own, as in ArchUnit, except that the arguments of `new Base(args) { }`, which PSI
 * puts in the anonymous class, are evaluated in the class around the anonymous class. A type parameter is no class.
 */
internal fun PsiElement.codeOrigin(): PsiClass? {
    var candidate = PsiTreeUtil.getParentOfType(this, PsiClass::class.java)
    while (candidate is PsiTypeParameter || (candidate is PsiAnonymousClass && PsiTreeUtil.isAncestor(candidate.argumentList, this, false))) {
        candidate = PsiTreeUtil.getParentOfType(candidate, PsiClass::class.java)
    }
    return candidate
}

/** True when this class is [aClass] or a class whose code lies in the code of [aClass], as [codeOrigin] tells. */
private fun PsiClass.isInsideCodeOf(aClass: PsiClass): Boolean = generateSequence(this) { it.codeOrigin() }.any { it == aClass }

/**
 * True when javac captures this local variable or parameter in a class that reads it: it is effectively final, which
 * javac requires, and not a constant variable (JLS 4.12.4), which javac inlines instead.
 */
private fun PsiVariable.isCapturable(): Boolean {
    if (hasModifierProperty(PsiModifier.FINAL)) return computeConstantValue() == null
    val scope = (this as? PsiParameter)?.declarationScope ?: PsiUtil.getVariableCodeBlock(this, null) ?: return false
    return ControlFlowUtil.isEffectivelyFinal(this, scope)
}

/**
 * The method that a superclass of [aClass] declares and that implements the interface method [method] in [aClass],
 * the first one up the superclass chain, as javac's `MethodSymbol.implementation` finds it. `null` when [aClass]
 * declares it, when none does, and when the implementation is abstract or not public.
 */
private fun inheritedImplementation(
    aClass: PsiClass,
    method: PsiMethod,
): PsiMethod? {
    val owner = method.containingClass ?: return null
    val interfaceSignature = method.getSignature(TypeConversionUtil.getMaybeSuperClassSubstitutor(owner, aClass, PsiSubstitutor.EMPTY) ?: return null)
    generateSequence(aClass) { it.superClass }.forEach { candidateClass ->
        val substitutor = TypeConversionUtil.getMaybeSuperClassSubstitutor(candidateClass, aClass, PsiSubstitutor.EMPTY) ?: return null
        val implementation = candidateClass.findMethodsByName(method.name, false).firstOrNull { candidate ->
            !candidate.isConstructor &&
                !candidate.hasModifierProperty(PsiModifier.STATIC) &&
                MethodSignatureUtil.isSubsignature(interfaceSignature, candidate.getSignature(substitutor))
        } ?: return@forEach
        val inherited = candidateClass != aClass &&
            implementation.hasModifierProperty(PsiModifier.PUBLIC) &&
            !implementation.hasModifierProperty(PsiModifier.ABSTRACT)
        return implementation.takeIf { inherited }
    }
    return null
}

/**
 * True for a pattern nested in the record pattern of a `switch` case that javac may merge with a neighboring case.
 *
 * javac (`TransPatterns.processCases`) merges consecutive cases whose labels are record patterns of the same record
 * type into one case that matches the components with a nested `typeSwitch`, so the nested patterns leave no
 * `instanceof` in the class file. Whether a nested check survives the merge depends on the shapes of the merged
 * patterns and differs between javac versions, so every nested pattern of a case next to a record pattern case of
 * the same type counts as merged.
 */
private fun PsiPattern.isInMergedSwitchCase(): Boolean {
    val topLevel = generateSequence(parent) { it.parent }
        .takeWhile { it.isRecordComponentList() || it.isRecordPattern() }
        .lastOrNull { it.isRecordPattern() } as? PsiPattern ?: return false
    val label = (topLevel.parent as? PsiCaseLabelElementList)?.parent as? PsiSwitchLabelStatementBase ?: return false
    val recordClass = topLevel.recordClass() ?: return true
    val labels = label.enclosingSwitchBlock?.body?.statements.orEmpty().filterIsInstance<PsiSwitchLabelStatementBase>()
    val index = labels.indexOf(label)
    return listOfNotNull(labels.getOrNull(index - 1), labels.getOrNull(index + 1)).any { neighbor ->
        val element = neighbor.caseLabelElementList?.elements?.singleOrNull()?.takeIf { it.isRecordPattern() } as? PsiPattern
        element?.recordClass()?.let { it == recordClass } ?: (element != null)
    }
}

private fun PsiPattern.recordClass(): PsiClass? = PsiUtil.resolveClassInClassTypeOnly(JavaPsiPatternUtil.getPatternTypeElement(this)?.type)

// The PSI interfaces of record patterns are experimental API, so record patterns and their component lists are told
// apart by their element types.
private fun PsiElement.isRecordPattern(): Boolean = node?.elementType == JavaElementType.DECONSTRUCTION_PATTERN

private fun PsiElement.isRecordComponentList(): Boolean = node?.elementType == JavaElementType.DECONSTRUCTION_LIST

/** True for a pattern that matches a component of a record pattern. */
private fun PsiPattern.isRecordComponentPattern(): Boolean = parent?.isRecordComponentList() == true

/** The patterns of the components of this record pattern. */
private fun PsiPattern.recordComponentPatterns(): List<PsiPattern> = children.firstOrNull { it.isRecordComponentList() }
    ?.let { PsiTreeUtil.getChildrenOfTypeAsList(it, PsiPattern::class.java) }
    .orEmpty()

/**
 * True inside an annotation or the default value of an annotation member, which the class file holds as constants
 * instead of code. ArchUnit reads the classes named there only for annotations of the class and its members.
 */
private fun PsiElement.isInAnnotationValue(): Boolean = PsiTreeUtil.getParentOfType(this, true, PsiAnnotation::class.java, PsiMember::class.java)
    .let { it is PsiAnnotation || it is PsiAnnotationMethod }

/** Every method that [method] overrides, directly or through the methods it overrides, each once. */
private fun overriddenMethods(method: PsiMethod): Collection<PsiMethod> {
    val overridden = LinkedHashSet<PsiMethod>()
    val pending = ArrayDeque(method.hierarchicalMethodSignature.superSignatures)
    while (pending.isNotEmpty()) {
        val signature = pending.removeFirst()
        if (overridden.add(signature.method)) pending.addAll(signature.superSignatures)
    }
    return overridden
}

/**
 * The erased parameter types followed by the erased return type of [this] as declared, as the binary names of a
 * descriptor, or `null` when a type does not resolve or is a local or anonymous class.
 */
private fun PsiMethod.erasedDescriptor(): List<String>? {
    val types = parameterList.parameters.map { it.type } + (returnType ?: return null)
    return types.map { type -> erasedTypeName(TypeConversionUtil.erasure(type) ?: return null) ?: return null }
}

private fun erasedTypeName(erased: PsiType): String? = when (erased) {
    is PsiPrimitiveType -> erased.canonicalText
    is PsiArrayType -> erasedTypeName(erased.componentType)?.let { "$it[]" }
    else -> PsiUtil.resolveClassInClassTypeOnly(erased)?.jvmBinaryName
}

/** The target of [psiClass], without a name for a local or anonymous class or a class nested in one. A type parameter is no class. */
private fun classTarget(psiClass: PsiClass?): DependencyTarget? {
    if (psiClass == null || psiClass is PsiTypeParameter) return null
    val packageName = (psiClass.containingFile as? PsiClassOwner)?.packageName ?: return null
    return DependencyTarget(psiClass.jvmBinaryName, packageName, psiClass)
}

/**
 * The classes ArchUnit depends on for the erased [type]: the class, or for an array the element class followed by the
 * array type of every dimension. A primitive, and the element of a primitive array, is no dependency.
 */
private fun erasedTargets(type: PsiType): List<DependencyTarget> {
    val erased = TypeConversionUtil.erasure(type) ?: return emptyList()
    if (erased !is PsiArrayType) return listOfNotNull(classTarget(PsiUtil.resolveClassInClassTypeOnly(erased)))
    val component = erased.deepComponentType
    val element = if (component is PsiPrimitiveType) null else classTarget(PsiUtil.resolveClassInClassTypeOnly(component)) ?: return emptyList()
    return arrayTargets(element, component, erased.arrayDimensions)
}

/**
 * [erasedTargets] of [type], or nothing for an intersection, a union, or a captured wildcard, whose erasure by javac
 * depends on an order or an inference that the PSI does not prove.
 */
private fun provenErasedTargets(type: PsiType): List<DependencyTarget> = when (type) {
    is PsiIntersectionType, is PsiDisjunctionType, is PsiCapturedWildcardType -> emptyList()
    else -> erasedTargets(type)
}

/** [element], unless the element is primitive, followed by the array type of every dimension from the outermost. */
private fun arrayTargets(
    element: DependencyTarget?,
    component: PsiType,
    dimensions: Int,
): List<DependencyTarget> {
    val elementType = element ?: DependencyTarget(component.canonicalText, JAVA_LANG)
    return listOfNotNull(element) + (dimensions downTo 1).map(elementType::arrayOf)
}

/** The array type of [dimensions] of this element class or primitive. */
private fun DependencyTarget.arrayOf(dimensions: Int): DependencyTarget = copy(name = name?.plus("[]".repeat(dimensions)), arrayDimensions = dimensions)
