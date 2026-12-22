package io.github.archunitlens.rules

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.ArchUnitReferenceDsl
import io.github.archunitlens.testing.RealJdkAndArchUnitProjectDescriptor

/**
 * Every DSL name the parser recognizes must exist in the ArchUnit reference version at the position where the parser
 * accepts it; otherwise no compiling rule can contain it and the parser code for it is dead. The reference types are
 * read as compiled PSI from the JAR that the `test` task attaches, with inherited methods, as a user's chain sees them.
 *
 * The entry point table is checked row by row against the class that owns each row, `ArchRuleDefinition` with its
 * `Creator` or `Architectures`; `LayerRuleSpecReferenceTest` checks the chain after an entry point of `Architectures`.
 * Member positions are checked against the union of the member subject types, and each member row against the type
 * that `that()` or `should()` returns for every subject of its subject column, so a name that only some subjects declare
 * passes only for those subjects. ArchUnit methods that the parser does not support are not listed here: the DSL
 * comparison of the ArchUnit reference version reports upstream additions.
 */
class DslReferenceNameTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    private val reference get() = ArchUnitReferenceDsl(project)

    fun testEveryParserNameExistsInTheReferenceAtItsPosition() {
        val missing = namesMissingFromReference(parserPositions())
        assertTrue("Parser names that ArchUnit does not declare at that position: $missing", missing.isEmpty())
    }

    fun testReportsAParserNameThatTheReferenceDoesNotDeclare() {
        val reference = parserPositions().getValue("MEMBER_CONDITION_LEAF_NAMES").second
        assertTrue(reference.contains("haveNameNotMatching"))
        assertFalse(reference.contains("notHaveNameMatching"))

        val inventedName = ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES + "notHaveNameMatching"
        val withInventedName = parserPositions() + ("MEMBER_CONDITION_LEAF_NAMES" to (inventedName to reference))
        assertEquals(
            mapOf("MEMBER_CONDITION_LEAF_NAMES" to setOf("notHaveNameMatching")),
            namesMissingFromReference(withInventedName),
        )
    }

    fun testEveryMemberRowExistsInTheReferenceTypeOfEachOfItsSubjects() {
        SUBJECT_ENTRY_POINTS.values.forEach { positive ->
            assertEquals(reference.subjectTypes(positive), reference.subjectTypes("no${positive.replaceFirstChar(Char::uppercase)}"))
        }
        val missing = rowsMissingFromSubjectTypes(MEMBER_TABLES)
        assertTrue("Member rows that the type of one of their subjects does not declare: $missing", missing.isEmpty())
    }

    /**
     * A member row lists every subject whose reference type declares the method, so no rule that compiles is left out for
     * its subject (#159).
     */
    fun testEveryMemberRowListsEverySubjectThatTheReferenceDeclaresItFor() {
        val unlisted = MEMBER_TABLES.values.flatMap { (rows, clause) ->
            rows.flatMap { row ->
                SUBJECT_ENTRY_POINTS
                    .filter { (subject, entryPoint) -> subject !in row.subjects && row.name in reference.methodNames(clause.typeOf(reference.subjectTypes(entryPoint))) }
                    .map { (subject, _) -> "${row.name} for $subject" }
            }
        }
        assertEquals(emptyList<String>(), unlisted)
    }

    /**
     * `beStatic` is declared by `MethodsShould` and `FieldsShould`, but not by `CodeUnitsShould` of `codeUnits()` and
     * `constructors()`, or by `MembersShould`.
     */
    fun testReportsAMemberRowWhoseSubjectTypeDoesNotDeclareIt() {
        val constructorTypes = reference.subjectTypes("constructors")
        assertEquals("CodeUnitsThat" to "CodeUnitsShould", constructorTypes)
        assertFalse(reference.methodNames(constructorTypes.second).contains("beStatic"))

        val everySubject = DslLeaf("beStatic", DslArguments.None, RulePolarity.entries.toSet(), MEMBER_SUBJECTS.toSet()) { "flag" }
        val withEverySubject = MEMBER_TABLES + ("MEMBER_CONDITION_LEAVES" to (MEMBER_CONDITION_LEAVES.filter { it.name != "beStatic" } + everySubject to Clause.SHOULD))
        assertEquals(
            mapOf("MEMBER_CONDITION_LEAVES" to setOf("beStatic for Members", "beStatic for CodeUnits", "beStatic for Constructors")),
            rowsMissingFromSubjectTypes(withEverySubject),
        )
    }

    /**
     * The entry point table has one row per public static method of each [EntryPointOwner]; its subject, argument and
     * `Creator` columns follow from the class each method returns, the parameter types of its overloads, and the methods
     * of `ArchRuleDefinition.Creator`; and its polarity column pairs each negative row with the positive one it negates.
     */
    fun testEveryEntryPointRowMatchesTheReference() {
        assertEquals(emptyList<String>(), entryPointRowsDifferingFromReference(ARCHUNIT_ENTRY_POINTS))
    }

    fun testReportsAnEntryPointRowThatDiffersFromTheReference() {
        val rows = ARCHUNIT_ENTRY_POINTS.mapNotNull { row ->
            when (row.name) {
                "noCodeUnits" -> null
                "noConstructors" -> SubjectEntryPoint("noConstructors", SubjectKind.Methods, RulePolarity.NEGATIVE, EntryPointPath.METADATA_ONLY)
                "noMembers" -> SubjectEntryPoint("noMembers", SubjectKind.Members, RulePolarity.POSITIVE, EntryPointPath.METADATA_ONLY)
                "theClass" -> SubjectEntryPoint("theClass", SubjectKind.SingleClass, RulePolarity.POSITIVE, EntryPointPath.METADATA_ONLY)
                "fields" -> SubjectEntryPoint("fields", SubjectKind.Fields, RulePolarity.POSITIVE, EntryPointPath.METADATA_ONLY, onCreator = false)
                "onionArchitecture" -> null
                "layeredArchitecture" -> ArchitectureEntryPoint("layeredArchitecture", ruleType = "com.example.Layers", LayerChainType.LAYER_DEFINITION)
                else -> row
            }
        } + SubjectEntryPoint("noCodeUnit", SubjectKind.CodeUnits, RulePolarity.NEGATIVE, EntryPointPath.METADATA_ONLY) +
            ArchitectureEntryPoint("classes", ruleType = "com.example.Layers", LayerChainType.LAYERED_ARCHITECTURE)
        assertEquals(
            listOf(
                "classes: Architectures does not declare it",
                "fields: on Creator is false, but Creator declares it",
                "layeredArchitecture: chain type LAYER_DEFINITION, but it returns com.tngtech.archunit.library.Architectures.LayeredArchitecture.DependencySettings",
                "layeredArchitecture: rule type com.example.Layers, but its rules are com.tngtech.archunit.library.Architectures.LayeredArchitecture",
                "noCodeUnit: ArchRuleDefinition does not declare it",
                "noCodeUnits: no row",
                "noConstructors: subject Methods, but it returns GivenConstructors",
                "noMembers: polarity POSITIVE, but its name negates members",
                "onionArchitecture: no row",
                "theClass: argument NONE, but its overloads take [[java.lang.Class], [java.lang.String]]",
            ),
            entryPointRowsDifferingFromReference(rows),
        )
    }

    /** Parser name set and the reference method names of its position, keyed by the name of the parser set. */
    private fun parserPositions(): Map<String, Pair<Set<String>, Set<String>>> {
        val classesThat = reference.methodNames("ClassesThat")
        val membersThat = reference.methodNames("MembersThat", "MethodsThat", "FieldsThat", "CodeUnitsThat")
        val membersShould = reference.methodNames("MembersShould", "MethodsShould", "FieldsShould", "CodeUnitsShould")
        return mapOf(
            "ARCHUNIT_SUBJECT_ENTRY_POINTS" to (ARCHUNIT_SUBJECT_ENTRY_POINTS to reference.entryPointNames()),
            "CLASS_PREDICATE_LEAF_NAMES" to (ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES to classesThat),
            "CLASS_CONDITION_LEAF_NAMES" to (ArchRuleParser.CLASS_CONDITION_LEAF_NAMES to reference.methodNames("ClassesShould")),
            "CODE_ACCESS_CONDITION_LEAF_NAMES" to (ArchRuleParser.CODE_ACCESS_CONDITION_LEAF_NAMES to reference.methodNames("ClassesShould")),
            "DEPENDENCY_CONDITION_LEAF_NAMES" to (ArchRuleParser.DEPENDENCY_CONDITION_LEAF_NAMES to reference.methodNames("ClassesShould")),
            "MEMBER_PREDICATE_LEAF_NAMES" to (ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES to membersThat),
            "MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES" to (ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES to classesThat),
            "MEMBER_CONDITION_LEAF_NAMES" to (ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES to membersShould),
        )
    }

    /** How [rows] differ from the classes that own them in the reference version, one sorted line per difference. */
    private fun entryPointRowsDifferingFromReference(rows: List<DslEntryPoint>): List<String> = EntryPointOwner.entries
        .flatMap { owner -> entryPointRowsDifferingFromOwner(owner, rows.filter { it.owner == owner }) }
        .sorted()

    private fun entryPointRowsDifferingFromOwner(
        owner: EntryPointOwner,
        rows: List<DslEntryPoint>,
    ): List<String> {
        val declared = reference.entryPoints(owner.qualifiedName)
        val creator = if (owner == EntryPointOwner.ARCH_RULE_DEFINITION) reference.creatorEntryPoints() else emptyMap()
        val ownerName = owner.qualifiedName.substringAfterLast('.')
        val byName = rows.associateBy { it.name }
        val differences = mutableListOf<String>()
        (declared.keys - byName.keys).mapTo(differences) { "$it: no row" }
        (byName.keys - declared.keys).mapTo(differences) { "$it: $ownerName does not declare it" }
        (creator.keys - declared.keys).mapTo(differences) { "$it: Creator declares it, but ArchRuleDefinition does not" }
        rows.filter { it.name in declared }.forEach { row ->
            val signature = declared.getValue(row.name)
            when (row) {
                is PrefixEntryPoint -> if (signature.returnType != PREFIX_RETURN_TYPE) differences += "${row.name}: prefix, but it returns ${signature.returnType}"
                is SubjectEntryPoint -> if (row.subject != subjectOf(row.name, signature.returnType)) {
                    differences += "${row.name}: subject ${row.subject.javaClass.simpleName}, but it returns ${signature.returnType}"
                }
                is ArchitectureEntryPoint -> {
                    val ruleType = reference.ruleType(owner.qualifiedName, row.name)
                    if (row.ruleType != ruleType) differences += "${row.name}: rule type ${row.ruleType}, but its rules are $ruleType"
                    val chainType = signature.qualifiedReturnType
                    if (row.chainType.qualifiedName != chainType) differences += "${row.name}: chain type ${row.chainType}, but it returns $chainType"
                }
            }
            if (ARGUMENT_PARAMETER_TYPES.getValue(row.argument) != signature.parameterTypes) {
                differences += "${row.name}: argument ${row.argument}, but its overloads take ${signature.parameterTypes.sortedBy { it.toString() }}"
            }
            val onCreator = row.name in creator
            if (row.onCreator != onCreator) {
                differences += "${row.name}: on Creator is ${row.onCreator}, but Creator ${if (onCreator) "declares" else "does not declare"} it"
            }
            if (onCreator && creator.getValue(row.name) != signature) differences += "${row.name}: Creator declares another signature"
            if (row is SubjectEntryPoint) {
                val negated = negatedEntryPoint(row.name)
                val expected = if (negated == null) RulePolarity.POSITIVE else RulePolarity.NEGATIVE
                if (row.polarity != expected) {
                    differences += "${row.name}: polarity ${row.polarity}, but its name ${if (negated == null) "negates nothing" else "negates $negated"}"
                }
                if (negated != null && declared[negated] != signature) differences += "${row.name}: $negated has another signature"
            }
        }
        return differences
    }

    private fun namesMissingFromReference(positions: Map<String, Pair<Set<String>, Set<String>>>): Map<String, Set<String>> = positions
        .mapValues { (_, namesAndReference) -> namesAndReference.first - namesAndReference.second }
        .filterValues { it.isNotEmpty() }

    /**
     * The rows of each member table, as `name for Subject`, that the type of a subject of their subject column does not
     * declare: the type that the table's [Clause] returns after that subject's entry point.
     */
    private fun rowsMissingFromSubjectTypes(tables: Map<String, Pair<List<DslLeaf<*, *>>, Clause>>): Map<String, Set<String>> {
        val subjectTypes = MEMBER_SUBJECTS.associateWith { reference.subjectTypes(SUBJECT_ENTRY_POINTS.getValue(it)) }
        return tables.mapValues { (_, rowsAndClause) ->
            val (rows, clause) = rowsAndClause
            val declared = subjectTypes.mapValues { (_, types) -> reference.methodNames(clause.typeOf(types)) }
            rows.flatMap { row -> row.subjects.filter { row.name !in declared.getValue(it) }.map { "${row.name} for $it" } }.toSet()
        }.filterValues { it.isNotEmpty() }
    }

    /** The call that a member table follows, and which type of [ArchUnitReferenceDsl.subjectTypes] it returns. */
    private enum class Clause(val typeOf: (Pair<String, String>) -> String) {
        THAT({ it.first }),
        SHOULD({ it.second }),
    }

    private companion object {
        val MEMBER_TABLES: Map<String, Pair<List<DslLeaf<*, *>>, Clause>> = mapOf(
            "MEMBER_PREDICATE_LEAVES" to (MEMBER_PREDICATE_LEAVES to Clause.THAT),
            "MEMBER_CONDITION_LEAVES" to (MEMBER_CONDITION_LEAVES to Clause.SHOULD),
        )

        /** The class that `priority(...)` returns. */
        const val PREFIX_RETURN_TYPE = "Creator"

        /** The parameter types of the overloads of an entry point of each argument column. */
        val ARGUMENT_PARAMETER_TYPES: Map<EntryPointArgument, Set<List<String>>> = mapOf(
            EntryPointArgument.NONE to setOf(emptyList()),
            EntryPointArgument.CLASS to setOf(listOf("java.lang.Class"), listOf("java.lang.String")),
            EntryPointArgument.CLASSES_TRANSFORMER to setOf(listOf("com.tngtech.archunit.lang.ClassesTransformer")),
            EntryPointArgument.PRIORITY to setOf(listOf("com.tngtech.archunit.lang.Priority")),
        )

        /** The subject of the rules of the entry point [name] that returns [returnType]. */
        fun subjectOf(
            name: String,
            returnType: String,
        ): SubjectKind? = when (returnType) {
            "GivenObjects" -> SubjectKind.CustomTransformer(name)
            "GivenClasses" -> SubjectKind.Classes
            "GivenClass" -> SubjectKind.SingleClass
            "GivenMembers" -> SubjectKind.Members
            "GivenFields" -> SubjectKind.Fields
            "GivenCodeUnits" -> SubjectKind.CodeUnits
            "GivenConstructors" -> SubjectKind.Constructors
            "GivenMethods" -> SubjectKind.Methods
            else -> null
        }

        /**
         * The entry point that [name] negates by ArchUnit's naming, `noX()` of `x()` but for `no(...)` of `all(...)` and
         * `noClass(...)` of `theClass(...)`, which ArchUnit builds with the same arguments and return type and a negated
         * condition; `null` for a positive name.
         */
        fun negatedEntryPoint(name: String): String? = IRREGULAR_NEGATIONS[name] ?: when {
            name.length > 2 && name.startsWith("no") && name[2].isUpperCase() -> name.substring(2).replaceFirstChar(Char::lowercaseChar)
            else -> null
        }

        private val IRREGULAR_NEGATIONS = mapOf("no" to "all", "noClass" to "theClass")

        /** An ArchUnit entry point of each member subject; the negative one of a subject returns the same type. */
        val SUBJECT_ENTRY_POINTS = mapOf(
            MemberSubjectKind.Members to "members",
            MemberSubjectKind.Fields to "fields",
            MemberSubjectKind.CodeUnits to "codeUnits",
            MemberSubjectKind.Methods to "methods",
            MemberSubjectKind.Constructors to "constructors",
        )
    }
}
