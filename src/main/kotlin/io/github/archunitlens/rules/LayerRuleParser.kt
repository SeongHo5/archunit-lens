package io.github.archunitlens.rules

import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethodCallExpression

/**
 * Reads the chain of a `layeredArchitecture()` or `onionArchitecture()` rule into a [LayerRule] by the rows of
 * [LAYER_CHAIN_METHODS], apart from the paths of the `classes()`, member, and dependency rules in [ArchRuleParser], which
 * decides the entry point and its owner.
 */
internal object LayerRuleParser {
    private val METHODS: Map<Pair<LayerChainType, String>, LayerChainMethod<*>> = LAYER_CHAIN_METHODS.associateBy { it.on to it.name }

    private val METHOD_NAMES: Set<String> = LAYER_CHAIN_METHODS.mapTo(HashSet()) { it.name }

    /**
     * The rule of [callsWithSource], a chain without its trailing [modifiers] whose first call is ArchUnit's own entry point
     * and returns [entryType]; or the first call that is not read, or whose arguments are not statically known or rejected by
     * ArchUnit, as a reason that names it by its index in the chain.
     */
    fun parse(
        entryType: LayerChainType,
        callsWithSource: List<Pair<RawCall, PsiMethodCallExpression>>,
        modifiers: List<RuleModifier>,
    ): DslRead<LayerRule> {
        val draft = LayerRuleDraft()
        var type = entryType
        for (index in 1..callsWithSource.lastIndex) {
            val (call, source) = callsWithSource[index]
            val method = METHODS[type to call.name] ?: return blocked(call, index, kindOfUnreadCall(call, source))
            val applied = method.applyTo(draft, ArgumentReader(call, source, index, draft))
            if (applied is DslRead.Rejected) return applied
            type = method.returns
        }
        if (!type.isRule) {
            return blocked(callsWithSource.last().first, callsWithSource.lastIndex, UnsupportedCallKind.INCOMPLETE_CHAIN)
        }
        val unknownFlag = modifiers.indexOfFirst { it is RuleModifier.AllowEmptyShould && it.allowed == null }
        if (unknownFlag >= 0) {
            return DslRead.Rejected(
                UnsupportedReason.UnsupportedArgument("allowEmptyShould", 0, "value not statically known", callsWithSource.size + unknownFlag),
            )
        }
        val rule = draft.toRule(type)
        val optionalLayers = modifiers.lastEmptyShould() ?: rule.optionalLayers
        val lastCopy = modifiers.indexOfLast { it !is RuleModifier.AllowEmptyShould }
        val isCopiedOnion = rule.onionParts != null && lastCopy >= 0
        return DslRead.Value(
            rule.copy(
                optionalLayers = optionalLayers,
                describedAsOptional = modifiers.takeWhile { it !is RuleModifier.Because }.lastEmptyShould() ?: rule.optionalLayers,
                optionalLayersIfNotCopied = if (isCopiedOnion) modifiers.drop(lastCopy + 1).lastEmptyShould() ?: false else optionalLayers,
            ),
        )
    }

    private fun List<RuleModifier>.lastEmptyShould(): Boolean? = filterIsInstance<RuleModifier.AllowEmptyShould>().lastOrNull()?.allowed

    private fun blocked(
        call: RawCall,
        index: Int,
        kind: UnsupportedCallKind,
    ): DslRead.Rejected = DslRead.Rejected(UnsupportedReason.UnsupportedCall(call.name, index, kind))

    private fun kindOfUnreadCall(
        call: RawCall,
        source: PsiMethodCallExpression,
    ): UnsupportedCallKind = when {
        call.name in METHOD_NAMES -> UnsupportedCallKind.UNSUPPORTED_AT_POSITION
        RawCallExtractor.resolvesToArchUnitMethod(source) -> UnsupportedCallKind.UNSUPPORTED_METHOD
        else -> UnsupportedCallKind.UNKNOWN_METHOD
    }

    /** Reads the arguments of [call], the one at [index] of its chain, after the calls that [draft] holds. */
    private class ArgumentReader(
        private val call: RawCall,
        private val source: PsiMethodCallExpression,
        private val index: Int,
        private val draft: LayerRuleDraft,
    ) : LayerArgumentReader {
        override fun none(): DslRead<Unit> = if (call.arguments.isEmpty()) DslRead.Value(Unit) else invalidArity("0")

        override fun newLayer(): DslRead<String> = singleText { name -> "a layer name must not be empty".takeIf { name.isEmpty() } }

        override fun definedLayer(): DslRead<String> = singleText(::undefinedLayer)

        override fun definedLayers(): DslRead<List<String>> = texts(::undefinedLayer)

        override fun packageIdentifiers(): DslRead<List<String>> = texts(::invalidPackageIdentifierDetail)

        override fun partIdentifiers(): DslRead<List<String>> = values(call.arguments, ::invalidPackageIdentifierDetail)

        override fun namedPart(): DslRead<Pair<String, List<String>>> {
            if (call.arguments.isEmpty()) return invalidArity("at least 1")
            return when (val name = values(call.arguments.take(1)) { null }) {
                is DslRead.Rejected -> name
                is DslRead.Value -> values(call.arguments.drop(1), ::invalidPackageIdentifierDetail).map { name.value.single() to it }
            }
        }

        override fun flag(): DslRead<Boolean> {
            val argument = call.arguments.singleOrNull() ?: return invalidArity("1")
            val value = (source.argumentList.expressions.single() as? PsiLiteralExpression)?.value as? Boolean
            return value?.let { DslRead.Value(it) } ?: unsupported(argument, argument.kindName())
        }

        override fun originAndTarget(): DslRead<IgnoredLayerDependency> {
            if (call.arguments.size != 2) return invalidArity("2")
            val names = call.arguments.map { argument ->
                when (argument) {
                    is RawArgument.StringLiteral -> argument.value
                    is RawArgument.ClassLiteral -> {
                        val name = argument.resolvedQualifiedName
                            ?: return DslRead.Rejected(UnsupportedReason.UnresolvedSymbol(call.name, argument.canonicalName, index))
                        if (name.endsWith("[]") || name in PRIMITIVE_TYPE_NAMES) return unsupported(argument, "$name is not a class")
                        name
                    }
                    else -> return unsupported(argument, argument.kindName())
                }
            }
            return DslRead.Value(IgnoredLayerDependency(names[0], names[1]))
        }

        private fun undefinedLayer(name: String): String? = "no layer named '$name' is defined before this call".takeUnless { draft.defines(name) }

        private fun singleText(rejection: (String) -> String?): DslRead<String> = if (call.arguments.size == 1) texts(rejection).map { it.single() } else invalidArity("1")

        /** At least one String, read as [values] does. */
        private fun texts(rejection: (String) -> String?): DslRead<List<String>> = if (call.arguments.isEmpty()) invalidArity("at least 1") else values(call.arguments, rejection)

        /** The Strings of [arguments]; [rejection] says why ArchUnit rejects a value while it builds the rule, or `null`. */
        private fun values(
            arguments: List<RawArgument>,
            rejection: (String) -> String?,
        ): DslRead<List<String>> {
            val values = arguments.map { argument ->
                val value = (argument as? RawArgument.StringLiteral)?.value ?: return unsupported(argument, argument.kindName())
                rejection(value)?.let { return unsupported(argument, it) }
                value
            }
            return DslRead.Value(values)
        }

        private fun invalidArity(expected: String): DslRead.Rejected = DslRead.Rejected(UnsupportedReason.InvalidArity(call.name, expected, call.arguments.size, index))

        private fun unsupported(
            argument: RawArgument,
            kind: String,
        ): DslRead.Rejected = DslRead.Rejected(UnsupportedReason.UnsupportedArgument(call.name, argument.position, kind, index))
    }
}
