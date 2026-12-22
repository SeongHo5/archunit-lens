package io.github.archunitlens.rules.evaluator

/**
 * The JVM binary name of a class, as far as its declaration tells it: the [parts] with a number between each two of them.
 * javac numbers local and anonymous classes in the order in which it attributes them, which the PSI does not show, so
 * `Outer$1Local` has the parts `Outer$` and `Local`. A name without such a class in it is one part.
 *
 * A leaf on the name is decided when its verdict is the same for every number, and undecided when it depends on one.
 */
internal data class BinaryNameShape(private val parts: List<String>) {
    fun followedBy(text: String): BinaryNameShape = BinaryNameShape(parts.dropLast(1) + (parts.last() + text))

    fun followedByNumber(): BinaryNameShape = BinaryNameShape(parts + "")

    fun surroundedBy(
        prefix: String,
        suffix: String,
    ): BinaryNameShape = BinaryNameShape(listOf(prefix + parts.first()) + parts.drop(1)).followedBy(suffix)

    /** Whether [name] is the binary name, or `null` when a number decides it. */
    fun isNamed(name: String): Boolean? = when {
        parts.size == 1 -> parts.single() == name
        Regex(parts.joinToString("[1-9][0-9]*") { Regex.escape(it) }).matches(name) -> null
        else -> false
    }

    /**
     * Whether [pattern] matches the whole binary name, as ArchUnit's `haveNameMatching` does, or `null` when a number may
     * decide it.
     *
     * Every element of a pattern with [digitLoops] that takes a digit takes any digits, and any number of them. A name that
     * it matches is therefore also matched with a longer number in it, and with a shorter one that has as many digits as
     * the pattern has such elements, because of more digits two fall to the same element and those between them can go. So
     * numbers of one digit decide a match with every number, and numbers of that many digits decide that none matches.
     */
    fun matches(pattern: Regex): Boolean? {
        if (parts.size == 1) return pattern.matches(parts.single())
        val loops = digitLoops(pattern.pattern) ?: return null
        return when {
            pattern.matches(parts.joinToString("1")) -> true
            pattern.matches(parts.joinToString("1".repeat(maxOf(loops, 1)))) -> null
            else -> false
        }
    }

    private companion object {
        val DIGITS = '0'..'9'

        /** The escaped letters that stand for a class of characters; any other one may be an anchor, a reference, or a quotation. */
        const val CHARACTER_CLASS_LETTERS = "wWsSdD"

        /**
         * The number of elements of the regular expression [pattern] that take digits, when each of them takes all ten and
         * is repeated by `*` or `+`. `null` when one takes only some digits or only so many, such as `1`, `[0-5]+`, or `.`,
         * and for a construct that is not plain repetition and alternation: a counted or possessive quantifier, a group
         * other than `(...)` and `(?:...)`, and an escape or a character class of another form.
         */
        fun digitLoops(pattern: String): Int? {
            var loops = 0
            var index = 0
            while (index < pattern.length) {
                val end = when (pattern[index]) {
                    '(' -> {
                        if (pattern.startsWith("(?", index) && !pattern.startsWith("(?:", index)) return null
                        index += if (pattern.startsWith("(?:", index)) 3 else 1
                        continue
                    }
                    '|', '^', '$' -> {
                        index++
                        continue
                    }
                    '*', '+', '?', '{' -> return null
                    '\\' -> (index + 2).takeIf { pattern.isSupportedEscape(index) } ?: return null
                    '[' -> pattern.characterClassEnd(index) ?: return null
                    else -> index + 1
                }
                val quantifier = pattern.getOrNull(end)?.takeIf { it in "*+?" }
                // A second `+` makes the quantifier possessive; a second `?` makes it reluctant, which matches the same names.
                if (quantifier != null && pattern.getOrNull(end + 1) == '+') return null
                if (pattern[index] != ')') {
                    val element = Regex(pattern.substring(index, end))
                    val digits = DIGITS.count { element.matches(it.toString()) }
                    if (digits != 0) {
                        if (digits != DIGITS.count() || quantifier == null || quantifier == '?') return null
                        loops++
                    }
                }
                index = when {
                    quantifier == null -> end
                    pattern.getOrNull(end + 1) == '?' -> end + 2
                    else -> end + 1
                }
            }
            return loops
        }

        /** The end of the character class that starts at [start], or `null` when it is nested, an intersection, or quoted. */
        private fun String.characterClassEnd(start: Int): Int? {
            val first = if (getOrNull(start + 1) == '^') start + 2 else start + 1
            var index = first
            while (index < length) {
                when (this[index]) {
                    ']' -> return if (index == first) null else index + 1
                    '[', '&' -> return null
                    '\\' -> if (isSupportedEscape(index)) index++ else return null
                }
                index++
            }
            return null
        }

        private fun String.isSupportedEscape(index: Int): Boolean = getOrNull(index + 1)?.let { !it.isLetterOrDigit() || it in CHARACTER_CLASS_LETTERS } == true
    }
}
