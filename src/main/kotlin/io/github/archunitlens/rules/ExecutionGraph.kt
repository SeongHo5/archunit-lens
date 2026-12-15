package io.github.archunitlens.rules

import com.intellij.openapi.progress.ProgressManager

/** How a test class reaches a rule. */
enum class ExecutionVia {
    /** The rule is declared in the test class that runs. */
    DECLARED,

    /** The test class inherits the rule from a superclass or an interface. */
    INHERITED,

    /** The test class includes the rule's class through `@ArchTest ArchTests` fields, see [ExecutionPath.inclusions]. */
    INCLUDED,
}

/** One `@ArchTest ArchTests` field on an inclusion route and the class it includes, both as JVM binary names. */
data class InclusionStep(
    val fieldOwner: String,
    val fieldName: String,
    val includedClass: String,
)

/**
 * One way ArchUnit's JUnit 5 engine runs a rule: [runnableClass] is the test class whose `@AnalyzeClasses` the engine
 * finds and whose [scope] it imports, and [via] with [inclusions] says how that class reaches the rule.
 *
 * A path whose scope cannot be proven has [AnalyzeScope.Unknown]; [inclusionCycle] marks one whose inclusion route
 * runs into a cycle, which the engine cannot run (its discovery overflows the stack).
 *
 * The engine imports only classes on the classpath of the JVM it runs in, which is the test runtime classpath of the
 * module of [runnableFileUrl]. Discovery sets that [module] by name on every collection; it is `null` until then and
 * when the file no longer belongs to a module, and such a path imports no file, see [importsFile]. Discovery sets the
 * [baseline] of that module with it.
 */
data class ExecutionPath(
    val runnableClass: String,
    val via: ExecutionVia,
    val inclusions: List<InclusionStep>,
    val scope: AnalyzeScope,
    val inclusionCycle: Boolean = false,
    val runnableFileUrl: String = "",
    val module: String? = null,
    val baseline: VerdictBaseline = VerdictBaseline.UNKNOWN,
)

/**
 * One `@ArchTest` declaration project-wide: its [id] and the URL of the file that declares it. Two modules can each
 * declare a class of the same binary name, so the id alone does not tell their rules apart.
 */
internal data class DeclaredRuleKey(
    val fileUrl: String,
    val id: RuleId,
)

/** The execution paths of every reachable rule declaration, and the declarations that some ignored path reaches. */
internal data class ExecutionGraphResult(
    val paths: Map<DeclaredRuleKey, List<ExecutionPath>>,
    val ignoredKeys: Set<DeclaredRuleKey>,
)

/**
 * Computes which test classes run which `@ArchTest` members, following ArchUnit 1.4.1's JUnit 5 engine
 * (`ArchUnitTestDescriptor`, `ReflectionUtils`, `ElementResolver` of `archunit-junit5-engine`):
 *
 * - A class runs when the depth-first search over `Class.getAnnotations()` finds `@AnalyzeClasses`: the annotations a
 *   superclass passes on through `@Inherited` come first, then the class's own, each followed through its
 *   runtime-retained meta-annotations in declaration order, the order javac writes and reflection returns. The first
 *   `@AnalyzeClasses` found decides the scope.
 * - It runs the `@ArchTest` members of itself, its superclasses, and all their interfaces, collected in the order
 *   class, superclass chain (each with its interfaces), then its own interfaces. A member hides a later one of the
 *   same kind and name; two same-name methods of one class hide each other and both later ones, because their order
 *   is not defined.
 * - An `@ArchTest ArchTests` field includes the members of the class passed to `ArchTests.in(...)`, collected the same
 *   way, transitively, with the scope of the class that runs.
 * - `@ArchIgnore` skips a path when it is on the class that runs, on an inclusion field or an included class on the
 *   route, or on the member, directly or as a meta-annotation. A class also counts as ignored when one of its
 *   interfaces carries it, transitively, or when a superclass carries an `@Inherited` annotation that carries it, as
 *   JUnit's `AnnotationSupport.findAnnotation` looks it up; `@ArchIgnore` written on a superclass has no effect.
 *
 * With `@RunWith(ArchUnitRunner.class)` on the class or a superclass, members reached only through interfaces are not
 * counted, because the JUnit 4 runner does not collect them. That runner reads `@ArchIgnore` only where it is written
 * on the class or member; the JUnit 5 lookup above, applied to it too, can only leave rules out.
 *
 * [facts] returns the facts of a class, or `null` when it no longer resolves. Classes are told apart by their file, so
 * two modules that each declare a class with one binary name give two classes, each with its own paths.
 */
internal class ExecutionGraph(
    private val facts: (ClassRef) -> ClassFacts?,
) {
    private val visibleAnnotations = HashMap<ClassRef, List<AnnotationFact>>()
    private val ignoredClasses = HashMap<ClassRef, Boolean>()
    private val paths = LinkedHashMap<DeclaredRuleKey, MutableList<ExecutionPath>>()
    private val ignoredKeys = HashSet<DeclaredRuleKey>()

    fun compute(candidates: Collection<ClassRef>): ExecutionGraphResult {
        candidates.distinct().forEach(::addPathsFrom)
        return ExecutionGraphResult(paths.mapValues { it.value.toList() }, ignoredKeys.toSet())
    }

    private fun addPathsFrom(runnable: ClassRef) {
        ProgressManager.checkCanceled()
        val runnableFacts = facts(runnable) ?: return
        val scope = scopeOf(runnableFacts) ?: return
        val skipInterfaces = !runnableFacts.isInterface && runsWithJunit4Runner(runnableFacts)
        for ((owner, member) in collectMembers(runnable, skipInterfaces)) {
            val ignored = isIgnored(runnableFacts) || member.archIgnored
            val via = if (owner == runnable) ExecutionVia.DECLARED else ExecutionVia.INHERITED
            record(owner.ruleKey(member), ExecutionPath(runnable.binaryName, via, emptyList(), scope, runnableFileUrl = runnable.fileUrl), ignored)
            val target = member.inclusion as? InclusionTarget.Resolved ?: continue
            val route = Route(runnable, scope)
            route.include(owner, member.name, target.target, Inclusions.NONE, ignored)
            route.flush()
        }
    }

    /** The inclusion steps of a route so far, with the classes they included. */
    private class Inclusions(
        val steps: List<InclusionStep>,
        val included: List<ClassRef>,
    ) {
        fun plus(
            step: InclusionStep,
            target: ClassRef,
        ) = Inclusions(steps + step, included + target)

        companion object {
            val NONE = Inclusions(emptyList(), emptyList())
        }
    }

    /** The paths below one top-level inclusion field; a cycle anywhere below it leaves all of them unproven. */
    private inner class Route(
        private val runnable: ClassRef,
        private val scope: AnalyzeScope,
    ) {
        private val recorded = ArrayList<Triple<DeclaredRuleKey, ExecutionPath, Boolean>>()
        private var cycle = false

        fun include(
            fieldOwner: ClassRef,
            fieldName: String,
            target: ClassRef,
            before: Inclusions,
            ignoredBefore: Boolean,
        ) {
            ProgressManager.checkCanceled()
            if (target in before.included || target == runnable) {
                cycle = true
                return
            }
            val includedFacts = facts(target) ?: return
            val inclusions = before.plus(InclusionStep(fieldOwner.binaryName, fieldName, target.binaryName), target)
            val ignored = ignoredBefore || isIgnored(includedFacts)
            for ((owner, member) in collectMembers(target, skipInterfaces = false)) {
                val memberIgnored = ignored || member.archIgnored
                val path = ExecutionPath(runnable.binaryName, ExecutionVia.INCLUDED, inclusions.steps, scope, runnableFileUrl = runnable.fileUrl)
                recorded += Triple(owner.ruleKey(member), path, memberIgnored)
                val next = member.inclusion as? InclusionTarget.Resolved ?: continue
                include(owner, member.name, next.target, inclusions, memberIgnored)
            }
        }

        fun flush() {
            recorded.forEach { (key, path, ignored) ->
                record(key, if (cycle) path.copy(scope = AnalyzeScope.Unknown, inclusionCycle = true) else path, ignored)
            }
        }
    }

    private fun record(
        key: DeclaredRuleKey,
        path: ExecutionPath,
        ignored: Boolean,
    ) {
        if (ignored) ignoredKeys += key else paths.getOrPut(key) { ArrayList() } += path
    }

    /**
     * JUnit's `findAnnotation(Class, ArchIgnore.class)`: the class's own annotations, its interfaces transitively, and
     * the `@Inherited` annotations it gets from its superclasses. `@ArchIgnore` is not `@Inherited`, so the superclasses
     * themselves are not searched.
     */
    private fun isIgnored(classFacts: ClassFacts): Boolean = ignoredClasses.getOrPut(classFacts.ref) {
        classFacts.archIgnored || hasIgnoredInterface(classFacts, HashSet()) || inheritsArchIgnore(classFacts)
    }

    private fun hasIgnoredInterface(
        classFacts: ClassFacts,
        visited: MutableSet<ClassRef>,
    ): Boolean = classFacts.interfaces.any { ref ->
        val interfaceFacts = ref?.takeIf(visited::add)?.let(facts) ?: return@any false
        interfaceFacts.archIgnored || hasIgnoredInterface(interfaceFacts, visited)
    }

    private fun inheritsArchIgnore(classFacts: ClassFacts): Boolean {
        val seen = hashSetOf(classFacts.ref)
        var current = classFacts.superclass?.takeIf(seen::add)?.let(facts)
        while (current != null) {
            if (current.passesOnArchIgnore) return true
            current = current.superclass?.takeIf(seen::add)?.let(facts)
        }
        return false
    }

    /** The scope the class runs with, or `null` when it does not run: no `@AnalyzeClasses` can be proven on it. */
    private fun scopeOf(classFacts: ClassFacts): AnalyzeScope? {
        var unresolvedBefore = false
        for (annotation in visibleAnnotationsOf(classFacts, HashSet())) {
            when (val lookup = annotation.lookup) {
                is AnalyzeClassesLookup.Found -> {
                    return if (unresolvedBefore) AnalyzeScope.Unknown else lookup.template.resolveFor(classFacts.packageName)
                }
                AnalyzeClassesLookup.Unresolved -> unresolvedBefore = true
                AnalyzeClassesLookup.NotFound -> Unit
            }
        }
        return null
    }

    /** `Class.getAnnotations()`: the `@Inherited` annotations of the superclass first, then the class's own. */
    private fun visibleAnnotationsOf(
        classFacts: ClassFacts,
        visiting: MutableSet<ClassRef>,
    ): List<AnnotationFact> {
        visibleAnnotations[classFacts.ref]?.let { return it }
        if (!visiting.add(classFacts.ref)) return emptyList()
        val superclass = if (classFacts.isInterface) null else classFacts.superclass?.let(facts)
        val result = superclass?.let { visibleAnnotationsOf(it, visiting).filter(AnnotationFact::inherited) }.orEmpty().toMutableList()
        for (own in classFacts.annotations) {
            val replaced = result.indexOfFirst { own.typeName != null && it.typeName == own.typeName }
            if (replaced >= 0) result[replaced] = own else result += own
        }
        return result.also { visibleAnnotations[classFacts.ref] = it }
    }

    private fun runsWithJunit4Runner(classFacts: ClassFacts): Boolean {
        val seen = HashSet<ClassRef>()
        var current: ClassFacts? = classFacts
        while (current != null && seen.add(current.ref)) {
            if (current.runsWithArchUnitRunner) return true
            current = current.superclass?.let(facts)
        }
        return false
    }

    /** The members `getAllFields`/`getAllMethods` collect for [type], without the ones a same-kind, same-name member hides. */
    private fun collectMembers(
        type: ClassRef,
        skipInterfaces: Boolean,
    ): List<Pair<ClassRef, MemberFact>> {
        val seen = HashSet<Pair<RuleMemberKind, String>>()
        val result = ArrayList<Pair<ClassRef, MemberFact>>()
        for (owner in supertypesInOrder(type)) {
            val ownerFacts = facts(owner) ?: continue
            if (skipInterfaces && ownerFacts.isInterface) continue
            val byKey = ownerFacts.members.groupBy { it.kind to it.name }
            for ((key, members) in byKey) {
                if (!seen.add(key)) continue
                members.singleOrNull()?.let { result += owner to it }
            }
        }
        return result
    }

    private fun supertypesInOrder(type: ClassRef): Set<ClassRef> {
        val result = LinkedHashSet<ClassRef>()
        fun visit(ref: ClassRef) {
            if (!result.add(ref)) return
            val classFacts = facts(ref) ?: return
            classFacts.superclass?.let(::visit)
            classFacts.interfaces.forEach { it?.let(::visit) }
        }
        visit(type)
        return result
    }
}
