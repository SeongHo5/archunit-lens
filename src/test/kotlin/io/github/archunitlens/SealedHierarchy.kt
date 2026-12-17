package io.github.archunitlens

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import java.lang.reflect.Proxy

/**
 * Enumerates the concrete (non-sealed) subtypes of a sealed type through the JVM `PermittedSubclasses`
 * attribute, descending through nested sealed types. New subtypes appear here without any test edit.
 */
internal fun sealedLeaves(type: Class<*>): Set<Class<*>> {
    val permitted = type.permittedSubclasses ?: return setOf(type)
    return permitted.flatMapTo(linkedSetOf()) { sealedLeaves(it) }
}

/**
 * Fails when [samples] does not hold at least one entry per concrete subtype of [root], so adding a subtype to a
 * sealed hierarchy forces a display or message sample (and therefore a bundle entry) to be added to the test.
 */
internal fun assertSamplesCoverSealedLeaves(root: Class<*>, samples: Collection<Any>) {
    val leaves = sealedLeaves(root)
    val covered = samples.map { it.javaClass }.toSet()
    val missing = leaves - covered
    val unknown = covered - leaves
    check(missing.isEmpty() && unknown.isEmpty()) {
        "${root.simpleName}: samples out of sync with sealed subtypes; missing=${missing.map { it.simpleName }} " +
            "unknown=${unknown.map { it.simpleName }}"
    }
}

/**
 * Source pointer for models whose display or message code must never resolve PSI.
 */
@Suppress("UNCHECKED_CAST")
internal fun unresolvedSourcePointer(): SmartPsiElementPointer<out PsiElement> = Proxy.newProxyInstance(
    SmartPsiElementPointer::class.java.classLoader,
    arrayOf(SmartPsiElementPointer::class.java),
) { proxy, method, args ->
    when (method.name) {
        "toString" -> "UnresolvedSourcePointer"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        else -> error("Source pointer must not be resolved: ${method.name}")
    }
} as SmartPsiElementPointer<out PsiElement>
