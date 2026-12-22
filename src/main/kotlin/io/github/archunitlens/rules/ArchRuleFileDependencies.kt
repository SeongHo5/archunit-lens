package io.github.archunitlens.rules

import com.intellij.ide.highlighter.JavaClassFileType
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiImportStaticStatement
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPackage
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiTypeCastExpression
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock

/**
 * Project-wide modification counts that a rule file's discovery result can depend on,
 * read once before a collection parses any rule file.
 */
internal data class ArchRuleFileEnvironment(
    val projectRootModificationCount: Long,
    val dumbModeModificationCount: Long,
    val javaModificationCount: Long,
    val psiModificationCount: Long,
    val vfsStructureModificationCount: Long,
) {
    /**
     * Whether Java declarations may have appeared, disappeared, or moved. Directory moves change no Java PSI
     * count, so file creations, deletions, moves, and renames are counted as well.
     */
    fun javaDeclarationsMayDifferFrom(other: ArchRuleFileEnvironment): Boolean = javaModificationCount != other.javaModificationCount ||
        vfsStructureModificationCount != other.vfsStructureModificationCount

    companion object {
        fun capture(project: Project): ArchRuleFileEnvironment {
            val psiModificationTracker = PsiModificationTracker.getInstance(project)
            return ArchRuleFileEnvironment(
                projectRootModificationCount = ProjectRootModificationTracker.getInstance(project).modificationCount,
                dumbModeModificationCount = DumbService.getInstance(project).modificationTracker.modificationCount,
                javaModificationCount = psiModificationTracker.forLanguage(JavaLanguage.INSTANCE).modificationCount,
                psiModificationCount = psiModificationTracker.modificationCount,
                vfsStructureModificationCount = VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS.modificationCount,
            )
        }
    }
}

/**
 * Inputs one rule file's discovery result was derived from, recorded in the read action that parsed it.
 *
 * Besides the rule file itself, the result depends on the content of every project Java source file that a
 * consulted name resolved into: `@ArchTest`, `@ArchIgnore`, and `@AnalyzeClasses` declarations,
 * the declared types of `@ArchTest` fields and their supertypes, entry-point owners, class-literal targets, constants
 * and the constants their initializers use, binary string type lookups, the supertypes searched for inherited members, and
 * static-import owners. Compiled library classes change only with the project roots. Results are computed only
 * in smart mode, but smart mode does not mean the indexes are complete: after a root change, files of a new
 * library are indexed later, and a class that did not resolve before becomes resolvable without any further Java
 * or root change. The [DumbService] modification count, which advances with every indexing run and every scan
 * for unindexed files, therefore invalidates the results.
 *
 * A declaration outside Java sources and class files, such as a Kotlin light class, ties the result to every PSI change.
 *
 * Two sets of class names that do not exist yet can change the result when a class with that name appears. Both are
 * recorded per file that holds the reference and looked up in that file's resolve scope, the scope its resolution
 * used, so a class outside it changes nothing:
 * - [absentClassNames]: a name resolved through an on-demand or implicit `java.lang` import is shadowed by a class
 *   with the same simple name in the referencing file's package or in another on-demand imported package.
 * - [unresolvedClassNames]: the qualified names a name that did not resolve can denote, and those of its unresolved
 *   qualifier. A name that did not resolve also ties the result to every Java change and VFS file creation, deletion,
 *   move, or rename, as before.
 *
 * Both sets are looked up again when a Java or VFS structure change happened, and also when only the global PSI count
 * moved, because a declaration in another language can appear by an edit of an existing file without moving the Java
 * count. A lookup that finds none of them is not repeated until a count moves again. When the names cannot be listed,
 * as with a module import, the result is tied to every PSI change instead.
 *
 * A dependency file is recorded with its URL as well as its content stamp: a VFS move keeps the stamp but can
 * take the file out of the rule file's resolve scope.
 *
 * Only VFS files, URLs, class names, and counters are retained, never PSI.
 */
internal class ArchRuleFileDependencies private constructor(
    private val sourceFileStamps: Map<VirtualFile, SourceFileStamp>,
    private val absentClassNames: Map<VirtualFile, Set<String>>,
    private val unresolvedClassNames: Map<VirtualFile, Set<String>>,
    private val dependsOnJavaChanges: Boolean,
    private val dependsOnAllPsiChanges: Boolean,
    private val parsedIn: ArchRuleFileEnvironment,
) {
    /**
     * Returns these dependencies when every recorded input is unchanged, a copy stamped with the current counts
     * when only changes happened that cannot affect the result (so the same lookups are not repeated until the counts
     * move again), or `null` when the rule file must be parsed again.
     */
    @RequiresReadLock
    fun revalidate(
        psiManager: PsiManager,
        environment: ArchRuleFileEnvironment,
        lookups: ClassPresenceLookups,
    ): ArchRuleFileDependencies? {
        val unchanged = parsedIn.projectRootModificationCount == environment.projectRootModificationCount &&
            parsedIn.dumbModeModificationCount == environment.dumbModeModificationCount &&
            (!dependsOnAllPsiChanges || parsedIn.psiModificationCount == environment.psiModificationCount) &&
            sourceFileStamps.all { (file, recorded) ->
                file.isValid && file.url == recorded.url && psiManager.contentStamp(file) == recorded.contentStamp
            }
        return when {
            !unchanged -> null
            parsedIn.javaDeclarationsMayDifferFrom(environment) -> when {
                dependsOnJavaChanges || !absentClassNames.areStillAbsent(psiManager, lookups) -> null
                // No unresolved name is recorded without dependsOnJavaChanges. With dependsOnAllPsiChanges, either `unchanged`
                // has failed or the PSI count did not move (a VFS structure change without a PSI event). The absent names were
                // just looked up, so the PSI count is current too.
                else -> restamped(
                    parsedIn.copy(
                        javaModificationCount = environment.javaModificationCount,
                        vfsStructureModificationCount = environment.vfsStructureModificationCount,
                        psiModificationCount = environment.psiModificationCount,
                    ),
                )
            }
            parsedIn.psiModificationCount == environment.psiModificationCount -> this
            unresolvedClassNames.isEmpty() && absentClassNames.isEmpty() -> this
            !unresolvedClassNames.areStillAbsent(psiManager, lookups) || !absentClassNames.areStillAbsent(psiManager, lookups) -> null
            else -> restamped(parsedIn.copy(psiModificationCount = environment.psiModificationCount))
        }
    }

    private fun restamped(environment: ArchRuleFileEnvironment) = ArchRuleFileDependencies(
        sourceFileStamps = sourceFileStamps,
        absentClassNames = absentClassNames,
        unresolvedClassNames = unresolvedClassNames,
        dependsOnJavaChanges = dependsOnJavaChanges,
        dependsOnAllPsiChanges = dependsOnAllPsiChanges,
        parsedIn = environment,
    )

    /** Whether none of the names exists in the resolve scope of the file that refers to them. */
    private fun Map<VirtualFile, Set<String>>.areStillAbsent(
        psiManager: PsiManager,
        lookups: ClassPresenceLookups,
    ): Boolean = all { (file, names) ->
        val scope = file.takeIf { it.isValid }?.let(psiManager::findFile)?.resolveScope ?: return false
        names.none { lookups.exists(it, scope) }
    }

    companion object {
        /**
         * Records what [ArchRuleSourceFinder] and [ArchRuleParser] consulted for [file] and its [sources].
         * Must run in the read action that produced [sources], with [environment] captured before parsing.
         */
        @RequiresReadLock
        fun collect(
            file: PsiJavaFile,
            sources: List<ArchTestSource>,
            environment: ArchRuleFileEnvironment,
        ): ArchRuleFileDependencies {
            val collector = DependencyCollector(file)
            collector.collect(sources)
            return collector.toDependencies(environment)
        }

        /**
         * Records the declarations that [consulted] PSI resolved into, as [ExecutionFactsReader] reports them.
         * Must run in the read action that consulted them, with [environment] captured before.
         */
        @RequiresReadLock
        fun collectConsulted(
            consulted: Collection<PsiElement>,
            environment: ArchRuleFileEnvironment,
        ): ArchRuleFileDependencies {
            val collector = DependencyCollector(null)
            collector.collectConsulted(consulted)
            return collector.toDependencies(environment)
        }

        private fun DependencyCollector.toDependencies(environment: ArchRuleFileEnvironment) = ArchRuleFileDependencies(
            sourceFileStamps = sourceFileStamps,
            absentClassNames = absentClassNames,
            unresolvedClassNames = unresolvedClassNames,
            dependsOnJavaChanges = dependsOnJavaChanges,
            dependsOnAllPsiChanges = dependsOnAllPsiChanges,
            parsedIn = environment,
        )
    }
}

/**
 * Whether a class exists, looked up once per qualified name and scope within one collection, so rule files and
 * classes that wait for the same name share the lookup. Create one per collection; nothing of it outlives it.
 */
internal class ClassPresenceLookups(project: Project) {
    private val javaPsiFacade = JavaPsiFacade.getInstance(project)
    private val found = HashMap<Pair<String, GlobalSearchScope>, Boolean>()

    fun exists(
        qualifiedName: String,
        scope: GlobalSearchScope,
    ): Boolean = found.getOrPut(qualifiedName to scope) { javaPsiFacade.findClass(qualifiedName, scope) != null }
}

/**
 * Content version of [file] as seen by PSI: the committed document stamp when a document is loaded,
 * otherwise the VFS stamp. Unlike `PsiFile.getModificationStamp()`, it survives PSI being collected and
 * recreated, and every edit produces a new value even when the text hash does not change.
 */
internal fun PsiManager.contentStamp(file: VirtualFile): Long? = findViewProvider(file)?.modificationStamp

/** Where a dependency file was and which content version of it was read. */
internal data class SourceFileStamp(
    val url: String,
    val contentStamp: Long,
)

/**
 * Walks the references whose resolution [ArchRuleSourceFinder], [ArchRuleParser], and [ExecutionFactsReader] consult.
 * Keep it in sync with new resolution sites in those classes, or their cached results can become stale. Without a
 * [ruleFile], every file consulted is recorded.
 */
private class DependencyCollector(private val ruleFile: PsiJavaFile?) {
    private val ruleVirtualFile = ruleFile?.virtualFile
    private val trackedClasses = HashSet<PsiClass>()
    private val staticImportFiles = HashSet<PsiJavaFile>()
    private val visitedFields = HashSet<PsiField>()
    private val pendingSuperReferences = ArrayDeque<PsiJavaCodeReferenceElement>()

    val sourceFileStamps = LinkedHashMap<VirtualFile, SourceFileStamp>()
    val absentClassNames = LinkedHashMap<VirtualFile, MutableSet<String>>()
    val unresolvedClassNames = LinkedHashMap<VirtualFile, MutableSet<String>>()
    var dependsOnJavaChanges = false
        private set
    var dependsOnAllPsiChanges = false
        private set

    fun collect(sources: List<ArchTestSource>) {
        PsiTreeUtil.findChildrenOfType(ruleFile, PsiAnnotation::class.java).forEach(::trackDiscoveryAnnotation)
        PsiTreeUtil.findChildrenOfType(ruleFile, PsiField::class.java)
            .filter { field -> field.modifierList?.annotations?.any { it.nameReferenceElement?.referenceName == ARCH_TEST_NAME } == true }
            .forEach(::trackDeclaredType)
        trackArchIgnoreLookups()
        sources.forEach { source ->
            when (source) {
                is ArchRuleSource -> trackInitializer(source.initializer)
                is UnsupportedArchTestSource -> source.initializer?.let(::trackInitializer)
            }
        }
        flushSuperReferences()
    }

    /** Follows what [ExecutionFactsReader] consulted. */
    fun collectConsulted(consulted: Collection<PsiElement>) {
        consulted.forEach(::trackConsulted)
        flushSuperReferences()
    }

    private fun flushSuperReferences() {
        while (pendingSuperReferences.isNotEmpty()) {
            trackTypeReference(pendingSuperReferences.removeFirst())
        }
    }

    /**
     * `@ArchIgnore` counts on an `@ArchTest` member and on every enclosing class, directly or as a meta-annotation, so
     * every annotation type there and the meta-annotations followed from it are inputs. [ArchRuleSourceFinder] also reads the
     * annotation types of a field to tell whether they may generate code.
     */
    private fun trackArchIgnoreLookups() {
        val consulted = ArrayList<PsiElement>()
        val reader = ExecutionFactsReader(consulted)
        PsiTreeUtil.findChildrenOfAnyType(ruleFile, PsiField::class.java, PsiMethod::class.java)
            .filter { member -> member.modifierList?.annotations?.any { it.nameReferenceElement?.referenceName == ARCH_TEST_NAME } == true }
            .forEach { member ->
                reader.isArchIgnored(member)
                var enclosing = member.containingClass
                while (enclosing != null) {
                    reader.isArchIgnored(enclosing)
                    enclosing = enclosing.containingClass
                }
            }
        consulted.forEach(::trackConsulted)
    }

    private fun trackConsulted(element: PsiElement) {
        when (element) {
            is PsiAnnotation -> {
                element.nameReferenceElement?.let(::trackTypeReference)
                PsiTreeUtil.findChildrenOfType(element.parameterList, PsiClassObjectAccessExpression::class.java).forEach(::trackClassLiteral)
                PsiTreeUtil.findChildrenOfType(element.parameterList, PsiReferenceExpression::class.java).forEach(::trackValueReference)
                trackCastTypes(element.parameterList)
            }
            is PsiJavaCodeReferenceElement -> trackTypeReference(element)
            is PsiExpression -> {
                element.selfAndDescendants<PsiClassObjectAccessExpression>().forEach(::trackClassLiteral)
                element.selfAndDescendants<PsiMethodCallExpression>().forEach { trackMethodReference(it.methodExpression) }
            }
            else -> trackDeclaration(element)
        }
    }

    /**
     * [ArchRuleSourceFinder] tells `ArchRule`, its subtypes, `ArchTests`, and other types apart by the resolved class
     * hierarchy of an `@ArchTest` field's declared type. Whether other code uses a `private` field of a rule type of
     * `Architectures` depends on what the references with its name resolve to, and on its annotations, which
     * [trackArchIgnoreLookups] tracks.
     */
    private fun trackDeclaredType(field: PsiField) {
        val reference = field.typeElement?.innermostComponentReferenceElement ?: return
        trackTypeReference(reference)
        val declaredClass = reference.resolve() as? PsiClass ?: return
        trackHierarchy(declaredClass)
        val isArchitecture = declaredClass.qualifiedName in ArchRuleSourceFinder.ARCHITECTURE_ENTRY_POINTS_BY_RULE_TYPE
        if (isArchitecture && field.hasModifierProperty(PsiModifier.PRIVATE)) trackSameNameReferencesInNest(field)
    }

    /** `@ArchTest`, `@ArchIgnore`, and `@AnalyzeClasses` are recognized by resolved identity; other names cannot match. */
    private fun trackDiscoveryAnnotation(annotation: PsiAnnotation) {
        val reference = annotation.nameReferenceElement ?: return
        if (reference.referenceName !in DISCOVERY_ANNOTATION_NAMES) return
        trackTypeReference(reference)
        if (reference.referenceName != ANALYZE_CLASSES_NAME) return
        PsiTreeUtil.findChildrenOfType(annotation.parameterList, PsiClassObjectAccessExpression::class.java)
            .forEach(::trackClassLiteral)
        PsiTreeUtil.findChildrenOfType(annotation.parameterList, PsiReferenceExpression::class.java)
            .forEach(::trackValueReference)
        trackCastTypes(annotation.parameterList)
    }

    /**
     * The parser resolves only the root call among the DSL method names, and after a `priority(...)` root the call that
     * follows it, whose owner is the return type of the root and therefore follows from it. Any value in the chain can be
     * resolved or constant-folded (String arguments, package-list fields, `JavaModifier` constants, `because(...)`
     * reasons), so every non-call reference is tracked, including those nested in concatenations. A String argument
     * that names a type is looked up by its literal or constant value, so the class that value names is tracked too.
     */
    private fun trackInitializer(initializer: PsiExpression) {
        RawCallExtractor.callsWithSource(initializer).firstOrNull()?.second
            ?.takeIf { it.methodExpression.referenceName in ARCHUNIT_ENTRY_POINT_NAMES }
            ?.let { trackMethodReference(it.methodExpression) }
        initializer.selfAndDescendants<PsiClassObjectAccessExpression>().forEach(::trackClassLiteral)
        initializer.selfAndDescendants<PsiReferenceExpression>()
            .filterNot { reference -> (reference.parent as? PsiMethodCallExpression)?.methodExpression == reference }
            .forEach(::trackValueReference)
        trackCastTypes(initializer)
        initializer.selfAndDescendants<PsiMethodCallExpression>()
            .filter { it.methodExpression.referenceName in ArchRuleParser.TYPE_NAME_ARGUMENT_NAMES }
            .forEach { call ->
                call.argumentList.expressions.forEach { argument ->
                    trackBinaryTypeLookup(argument.constantString(), initializer)
                }
            }
    }

    private fun trackClassLiteral(literal: PsiClassObjectAccessExpression) {
        literal.operand.innermostComponentReferenceElement?.let(::trackTypeReference)
    }

    private fun trackBinaryTypeLookup(
        binaryName: String?,
        context: PsiElement,
    ) {
        if (binaryName.isNullOrEmpty()) return
        val found = findClassByBinaryName(context.project, binaryName, context.resolveScope)
        if (found == null) trackUnresolvedNames(context, binaryNameLookups(binaryName)) else trackDeclaration(found)
    }

    private fun trackMethodReference(expression: PsiReferenceExpression) {
        val results = expression.multiResolve(false)
        // The method is looked up in its qualifier or, without one, in the enclosing classes and static imports,
        // which are tracked below; a qualifier that is not a name has a type this walk does not follow.
        if (results.isEmpty()) {
            dependsOnJavaChanges = true
            if (expression.qualifierExpression?.let { it !is PsiJavaCodeReferenceElement } == true) dependsOnAllPsiChanges = true
        }
        results.forEach { result -> result.element?.let(::trackDeclaration) }
        expression.qualifierExpression?.let(::trackQualifier) ?: trackSimpleNameScope(expression)
    }

    private fun trackValueReference(reference: PsiReferenceExpression) {
        when (val target = reference.resolve()) {
            null -> trackUnresolved(reference)
            is PsiPackage -> Unit
            is PsiClass -> trackTypeReference(reference)
            is PsiField -> {
                trackDeclaration(target)
                reference.qualifierExpression?.let(::trackQualifier) ?: trackSimpleNameScope(reference)
                if (target !is PsiCompiledElement && visitedFields.add(target)) {
                    target.typeElement?.innermostComponentReferenceElement?.let(::trackTypeReference)
                    target.initializer?.let { initializer ->
                        initializer.selfAndDescendants<PsiReferenceExpression>()
                            .forEach(::trackValueReference)
                        trackCastTypes(initializer)
                    }
                    if (target.containingFile == ruleFile) trackSameNameReferencesInNest(target)
                }
            }
            else -> trackDeclaration(target)
        }
    }

    /**
     * `StaticClassFactResolver` resolves every reference with a package-list field's name in the rule class's
     * nest to prove the array is neither written nor escaped; a nested class's inherited field of the same name
     * decides whether such a reference is the rule's field.
     */
    private fun trackSameNameReferencesInNest(field: PsiField) {
        val nestHost = PsiTreeUtil.getTopmostParentOfType(field, PsiClass::class.java) ?: return
        nestHost.selfAndDescendants<PsiReferenceExpression>()
            .filter { it.referenceName == field.name }
            .forEach(::trackValueReference)
    }

    /** Cast types take part in constant folding and are type names, not reference expressions. */
    private fun trackCastTypes(expression: PsiElement) {
        expression.selfAndDescendants<PsiTypeCastExpression>()
            .forEach { cast -> cast.castType?.innermostComponentReferenceElement?.let(::trackTypeReference) }
    }

    private fun trackTypeReference(reference: PsiJavaCodeReferenceElement) {
        when (val target = reference.resolve()) {
            null -> trackUnresolved(reference)
            is PsiPackage -> Unit
            is PsiClass -> {
                trackDeclaration(target)
                if (!reference.isQualified) {
                    trackSimpleNameScope(reference)
                    if (!isShadowProof(reference, target)) trackShadowingClassNames(reference, target)
                } else if (target.containingClass != null) {
                    // A top-level class is qualified by its package; a member type is looked up in its qualifier.
                    reference.qualifier?.let(::trackQualifier)
                }
            }
            else -> trackDeclaration(target)
        }
    }

    /** A qualified member is looked up in the qualifier's type hierarchy. */
    private fun trackQualifier(qualifier: PsiElement) {
        if (qualifier !is PsiJavaCodeReferenceElement) {
            dependsOnJavaChanges = true
            return
        }
        when (val target = qualifier.resolve()) {
            null -> trackUnresolved(qualifier)
            is PsiPackage -> Unit
            is PsiClass -> {
                trackTypeReference(qualifier)
                trackHierarchy(target)
            }
            else -> if (qualifier is PsiReferenceExpression) trackValueReference(qualifier) else trackDeclaration(target)
        }
    }

    /** A simple name is looked up in the enclosing classes, their supertypes, and the static imports. */
    private fun trackSimpleNameScope(reference: PsiElement) {
        if (reference.containingFile is PsiCompiledElement) return
        var enclosing = PsiTreeUtil.getParentOfType(reference, PsiClass::class.java)
        while (enclosing != null) {
            trackHierarchy(enclosing)
            enclosing = PsiTreeUtil.getParentOfType(enclosing, PsiClass::class.java)
        }
        (reference.containingFile as? PsiJavaFile)?.let(::trackStaticImports)
    }

    /**
     * A reference that did not resolve depends on Java changes, as before, and on the classes [candidateNames] lists,
     * which a declaration in another language can add without a Java change.
     */
    private fun trackUnresolved(reference: PsiJavaCodeReferenceElement) {
        trackUnresolvedNames(reference, candidateNames(reference, asQualifier = false))
    }

    /**
     * Records the [names] that are absent in the resolve scope of [context]. A listed class that exists but did not
     * make the reference resolve, such as one of two ambiguous on-demand imports, is tracked as a declaration instead.
     * [names] `null` means the names cannot be listed, so every PSI change is followed.
     */
    private fun trackUnresolvedNames(
        context: PsiElement,
        names: Collection<String>?,
    ) {
        dependsOnJavaChanges = true
        val file = context.containingFile?.virtualFile
        if (names == null || file == null) {
            dependsOnAllPsiChanges = true
            return
        }
        val javaPsiFacade = JavaPsiFacade.getInstance(context.project)
        val scope = context.resolveScope
        val absent = names.filter { name -> javaPsiFacade.findClass(name, scope)?.also(::trackDeclaration) == null }
        if (absent.isNotEmpty()) unresolvedClassNames.getOrPut(file, ::LinkedHashSet).addAll(absent)
    }

    /**
     * The qualified names of the classes that would make [reference] resolve, or `null` when they cannot be listed.
     * A qualified name is looked up under the names its unresolved qualifier can denote, or under its package; a
     * qualifier that resolves to a class is followed through its hierarchy instead. A simple name is looked up as a
     * single-type import names it, in the file's package, in `java.lang`, and in every on-demand import (JLS 6.4.1,
     * 7.5); the enclosing classes, their supertypes, and the static imports that can declare it as a member are
     * tracked like those of a name that resolved. As a qualifier, a simple name can also be a top-level package.
     */
    private fun candidateNames(
        reference: PsiJavaCodeReferenceElement,
        asQualifier: Boolean,
    ): List<String>? {
        val name = reference.referenceName ?: return null
        val qualifier = reference.qualifier
        if (qualifier == null) {
            trackSimpleNameScope(reference)
            val names = simpleNameCandidates(reference, name) ?: return null
            return if (asQualifier) names + name else names
        }
        if (qualifier !is PsiJavaCodeReferenceElement) return null
        return when (val target = qualifier.resolve()) {
            // The qualifier's own names as well: a class that appears with one of them can inherit the member.
            null -> candidateNames(qualifier, asQualifier = true)?.let { qualifierNames -> qualifierNames.map { "$it.$name" } + qualifierNames }
            is PsiPackage -> listOf(if (target.qualifiedName.isEmpty()) name else "${target.qualifiedName}.$name")
            is PsiClass -> {
                trackQualifier(qualifier)
                emptyList()
            }
            else -> null
        }
    }

    private fun simpleNameCandidates(
        reference: PsiJavaCodeReferenceElement,
        name: String,
    ): List<String>? {
        val file = reference.containingFile as? PsiJavaFile ?: return null
        val imports = file.importList?.allImportStatements.orEmpty()
        // A module import (Java 25) makes every package its module exports visible on demand.
        if (imports.any { it !is PsiImportStatement && it !is PsiImportStaticStatement }) return null
        val singleTypeImports = imports.filterIsInstance<PsiImportStatement>()
            .filter { !it.isOnDemand }
            .mapNotNull { it.qualifiedName }
            .filter { it.substringAfterLast('.') == name }
        val onDemandContainers = imports.filterIsInstance<PsiImportStatement>()
            .filter { it.isOnDemand }
            .mapNotNull { it.qualifiedName }
        return singleTypeImports +
            (listOf(file.packageName, JAVA_LANG_PACKAGE) + onDemandContainers).map { container ->
                if (container.isEmpty()) name else "$container.$name"
            }
    }

    /**
     * A simple type name resolved in the same file, through a single-type or single-static import, from the
     * same package, or as a member type of an enclosing class hierarchy can only be shadowed by an edit to a
     * tracked file. A name found through an on-demand or implicit `java.lang` import can be shadowed by a
     * class that does not exist yet.
     */
    private fun isShadowProof(
        reference: PsiJavaCodeReferenceElement,
        target: PsiClass,
    ): Boolean {
        val file = reference.containingFile as? PsiJavaFile ?: return false
        val targetFile = target.containingFile
        if (targetFile == file) return true
        val qualifiedName = target.qualifiedName
        if (qualifiedName != null && file.importList?.findSingleClassImportStatement(qualifiedName) != null) return true
        val outerClass = target.containingClass
            ?: return (targetFile as? PsiJavaFile)?.packageName == file.packageName
        return file.importsStaticMember(outerClass, target.name) || reference.isInMemberScopeOf(outerClass)
    }

    /**
     * Same-package types take precedence over on-demand imports, and two on-demand imports of the same name are
     * ambiguous (JLS 6.4.1, 7.5.2), so only a class with this simple name in the referencing file's package, in
     * `java.lang`, or in one of its on-demand imported packages or classes can change the resolution. Member
     * types brought in by static on-demand imports come from owners that are already tracked.
     */
    private fun trackShadowingClassNames(
        reference: PsiJavaCodeReferenceElement,
        target: PsiClass,
    ) {
        val file = reference.containingFile as? PsiJavaFile
        val virtualFile = file?.virtualFile
        val name = reference.referenceName
        // A module import (Java 25) makes every package its module exports visible on demand; those packages
        // are not enumerated here.
        val importsModules = file?.importList?.allImportStatements.orEmpty()
            .any { it !is PsiImportStatement && it !is PsiImportStaticStatement }
        if (file == null || virtualFile == null || name == null || importsModules) {
            dependsOnJavaChanges = true
            dependsOnAllPsiChanges = true
            return
        }
        val onDemandContainers = file.importList?.importStatements.orEmpty()
            .filter { it.isOnDemand }
            .mapNotNull { it.qualifiedName }
        val names = (listOf(file.packageName, JAVA_LANG_PACKAGE) + onDemandContainers)
            .map { container -> if (container.isEmpty()) name else "$container.$name" }
            .filterNot { it == target.qualifiedName }
        if (names.isNotEmpty()) absentClassNames.getOrPut(virtualFile, ::LinkedHashSet).addAll(names)
    }

    private fun PsiJavaFile.importsStaticMember(
        owner: PsiClass,
        name: String?,
    ): Boolean = importList?.importStaticStatements?.any { statement ->
        !statement.isOnDemand && statement.referenceName == name && statement.resolveTargetClass() == owner
    } == true

    private fun PsiElement.isInMemberScopeOf(owner: PsiClass): Boolean {
        var enclosing = PsiTreeUtil.getParentOfType(this, PsiClass::class.java)
        while (enclosing != null) {
            if (enclosing == owner || enclosing.isInheritor(owner, true)) return true
            enclosing = PsiTreeUtil.getParentOfType(enclosing, PsiClass::class.java)
        }
        return false
    }

    private fun trackStaticImports(file: PsiJavaFile) {
        if (!staticImportFiles.add(file)) return
        file.importList?.importStaticStatements?.forEach { statement ->
            val owner = statement.resolveTargetClass()
            when {
                owner != null -> trackHierarchy(owner)
                else -> {
                    val reference = statement.importReference
                    val ownerReference = if (statement.isOnDemand) reference else reference?.qualifier as? PsiJavaCodeReferenceElement
                    if (ownerReference == null) trackUnresolvedNames(file, null) else trackUnresolved(ownerReference)
                }
            }
        }
    }

    /** Tracks [root] and its supertypes; their own supertype references are resolved by name as well. */
    private fun trackHierarchy(root: PsiClass) {
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current is PsiCompiledElement || !trackedClasses.add(current)) continue
            trackDeclaration(current)
            current.extendsList?.referenceElements?.let(pendingSuperReferences::addAll)
            current.implementsList?.referenceElements?.let(pendingSuperReferences::addAll)
            (current as? PsiAnonymousClass)?.baseClassReference?.let(pendingSuperReferences::add)
            current.supers.forEach(queue::addLast)
        }
    }

    private fun trackDeclaration(element: PsiElement) {
        val file = element.containingFile
        if (file == null) {
            dependsOnAllPsiChanges = true
            return
        }
        if (file is PsiCompiledElement && file.virtualFile?.fileType == JavaClassFileType.INSTANCE) return
        val virtualFile = file.virtualFile
        if (file !is PsiJavaFile || file is PsiCompiledElement || virtualFile == null) {
            // Light classes (for example over Kotlin sources) and non-physical PSI have no Java source to follow.
            dependsOnAllPsiChanges = true
            return
        }
        if (virtualFile == ruleVirtualFile) return
        sourceFileStamps.putIfAbsent(virtualFile, SourceFileStamp(virtualFile.url, file.viewProvider.modificationStamp))
    }

    /** The value [RawCallExtractor] reads for a String argument: a string literal or a compile-time constant. */
    private fun PsiExpression.constantString(): String? = JavaPsiFacade.getInstance(project)
        .constantEvaluationHelper
        .computeConstantExpression(this) as? String

    /** Includes the receiver: a rule initializer is its own last DSL call, and a constant may be a bare reference. */
    private inline fun <reified T : PsiElement> PsiElement.selfAndDescendants(): Collection<T> = PsiTreeUtil.findChildrenOfAnyType(this, false, T::class.java)
}

private const val ARCH_TEST_NAME = "ArchTest"
private const val JAVA_LANG_PACKAGE = "java.lang"
private const val ANALYZE_CLASSES_NAME = "AnalyzeClasses"
private val DISCOVERY_ANNOTATION_NAMES = setOf(ARCH_TEST_NAME, "ArchIgnore", ANALYZE_CLASSES_NAME)
