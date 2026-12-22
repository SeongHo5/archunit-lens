package io.github.archunitlens.rules.evaluator

import com.intellij.lang.java.JavaLanguage
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiDeclarationStatement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiEnumConstantInitializer
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.impl.light.LightElement
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.jvmBinaryName

/**
 * Where the class facts of a [PsiClass] come from. The target of a dependency can be any class that Java code names, not
 * only a class of the inspected sources.
 */
internal enum class ClassFactSource {
    /** A Java declaration, from which the facts are derived the way javac writes the class file. */
    JAVA_SOURCE,

    /** A class file, whose flags IntelliJ reads into the compiled class as they are: ArchUnit reads the same flags. */
    CLASS_FILE,

    /**
     * A class that neither holds, such as a Kotlin light class: its modifiers and kind follow the other language, not the
     * class file that its compiler writes, so only its name and package are known. The Kotlin plugin provides a light class
     * for a Kotlin class of a library as well.
     */
    FOREIGN,
    ;

    companion object {
        fun of(aClass: PsiClass): ClassFactSource = when {
            aClass is PsiCompiledElement -> CLASS_FILE
            aClass is LightElement || aClass.language != JavaLanguage.INSTANCE -> FOREIGN
            else -> JAVA_SOURCE
        }
    }
}

/**
 * Class facts that ArchUnit 1.4.1 reads from the class file, derived from the declaration the way javac writes them, or
 * read from the flags of a compiled class ([ClassFactSource.CLASS_FILE]). `null` means the declaration does not determine
 * the fact, so a rule that needs it produces no warning.
 *
 * Reads only the declaration and never resolves a reference.
 */
internal object ClassDeclarationFacts {
    /**
     * ArchUnit takes the simple name of a nested, local, or anonymous class from its `InnerClasses` entry (empty for an
     * anonymous class), but derives the simple name of a top-level class from its binary name, cutting at the last `$`.
     * A top-level name that contains `$` is therefore unknown.
     */
    fun simpleName(aClass: PsiClass): String? = when {
        aClass is PsiTypeParameter -> null
        aClass is PsiAnonymousClass -> ""
        aClass.isTopLevelDeclaration -> aClass.name?.takeUnless { '$' in it }
        else -> aClass.name
    }

    /**
     * The JVM binary name, which ArchUnit returns as the fully qualified name. Unknown for a local or anonymous class and
     * for every class declared inside one, because javac numbers them in attribution order.
     */
    fun binaryName(aClass: PsiClass): String? = aClass.jvmBinaryName

    /**
     * The JVM binary name of a class of a Java source or a class file, with a gap for each number that javac puts into the
     * name of a local or anonymous class: `Outer$` and the number, followed by the name of a local class
     * (`Check.localClassName`), where `Outer` is the class whose code declares it. A class nested in one continues that name.
     */
    fun binaryNameShape(aClass: PsiClass): BinaryNameShape? {
        binaryName(aClass)?.let { return BinaryNameShape(listOf(it)) }
        if (aClass is PsiTypeParameter || ClassFactSource.of(aClass) != ClassFactSource.JAVA_SOURCE) return null
        val outer = aClass.codeOrigin()?.let(::binaryNameShape) ?: return null
        return when {
            aClass is PsiAnonymousClass -> outer.followedBy("$").followedByNumber()
            aClass.isLocal -> aClass.name?.let { outer.followedBy("$").followedByNumber().followedBy(it) }
            else -> aClass.name?.let { outer.followedBy("$$it") }
        }
    }

    /** `null` only for a type parameter, which ArchUnit does not see as a class. */
    fun hasPosition(
        aClass: PsiClass,
        position: ClassPosition,
    ): Boolean? {
        if (aClass is PsiTypeParameter) return null
        val anonymous = aClass is PsiAnonymousClass
        val local = aClass.isLocal
        val member = !anonymous && !local && aClass.containingClass != null
        return when (position) {
            ClassPosition.TOP_LEVEL -> !anonymous && !local && !member
            ClassPosition.NESTED -> anonymous || local || member
            ClassPosition.MEMBER -> member
            ClassPosition.INNER -> (anonymous || local || member) && isStatic(aClass) == false
            ClassPosition.ANONYMOUS -> anonymous
            ClassPosition.LOCAL -> local
        }
    }

    /**
     * Whether ArchUnit reports `STATIC`, which it reads from the `InnerClasses` flags of a member class and from the class
     * flags otherwise. javac sets it for member classes declared `static`, for member interfaces, annotations, enums, and
     * records, and for every member of an interface; ArchUnit adds it for every record. Local and anonymous classes never
     * have it otherwise, even in a static context or for a local enum or interface.
     */
    fun isStatic(aClass: PsiClass): Boolean? {
        if (aClass is PsiTypeParameter) return null
        if (aClass is PsiCompiledElement) return compiledModifier(aClass, ClassModifier.STATIC)
        if (aClass.isRecord) return true
        if (aClass is PsiAnonymousClass || aClass.isLocal) return false
        val outer = aClass.containingClass ?: return false
        return aClass.hasModifierProperty(PsiModifier.STATIC) || aClass.isInterface || aClass.isEnum || outer.isInterface
    }

    /** Package-private means none of `PUBLIC`, `PROTECTED`, and `PRIVATE`, as in ArchUnit. */
    fun hasVisibility(
        aClass: PsiClass,
        visibility: ClassVisibility,
    ): Boolean? = when (visibility) {
        ClassVisibility.PUBLIC -> hasModifier(aClass, ClassModifier.PUBLIC)
        ClassVisibility.PROTECTED -> hasModifier(aClass, ClassModifier.PROTECTED)
        ClassVisibility.PRIVATE -> hasModifier(aClass, ClassModifier.PRIVATE)
        ClassVisibility.PACKAGE_PRIVATE -> {
            val access = listOf(ClassModifier.PUBLIC, ClassModifier.PROTECTED, ClassModifier.PRIVATE).map { hasModifier(aClass, it) }
            if (null in access) null else access.none { it == true }
        }
    }

    /**
     * Whether ArchUnit reports [modifier] for the class. ArchUnit reads a member class's modifiers from its `InnerClasses`
     * entry, where javac keeps the declared access, and every other class's from the class flags, where a local or
     * anonymous class has no access modifier.
     */
    fun hasModifier(
        aClass: PsiClass,
        modifier: ClassModifier,
    ): Boolean? {
        if (aClass is PsiTypeParameter) return null
        if (aClass is PsiCompiledElement) return compiledModifier(aClass, modifier)
        val member = aClass !is PsiAnonymousClass && !aClass.isLocal && aClass.containingClass != null
        return when (modifier) {
            ClassModifier.PUBLIC -> when {
                aClass is PsiAnonymousClass || aClass.isLocal -> false
                member && aClass.containingClass?.isInterface == true -> true
                else -> aClass.hasExplicitModifier(PsiModifier.PUBLIC)
            }
            ClassModifier.PROTECTED -> member && aClass.hasExplicitModifier(PsiModifier.PROTECTED)
            ClassModifier.PRIVATE -> member && aClass.hasExplicitModifier(PsiModifier.PRIVATE)
            ClassModifier.STATIC -> isStatic(aClass)
            ClassModifier.FINAL -> if (aClass is PsiAnonymousClass) aClass is PsiEnumConstantInitializer else aClass.hasModifierProperty(PsiModifier.FINAL)
            ClassModifier.ABSTRACT -> isAbstract(aClass)
            ClassModifier.SYNTHETIC -> false
        }
    }

    /**
     * javac marks interfaces and annotations abstract, and an enum when it has an abstract method that a constant body
     * implements. That method may also come from an implemented interface, which only resolution could tell, so an enum
     * with constant bodies that implements an interface and declares no abstract method is unknown.
     */
    private fun isAbstract(aClass: PsiClass): Boolean? = when {
        aClass is PsiAnonymousClass -> false
        aClass.isInterface -> true
        aClass.isEnum -> when {
            aClass.fields.none { it is PsiEnumConstant && it.initializingClass != null } -> false
            aClass.methods.any { it.hasModifierProperty(PsiModifier.ABSTRACT) } -> true
            aClass.implementsList?.referenceElements.isNullOrEmpty() -> false
            else -> null
        }
        else -> aClass.hasExplicitModifier(PsiModifier.ABSTRACT)
    }

    /**
     * [modifier] of a compiled class, read from the flags of its class file as ArchUnit reads them, never derived from what
     * javac would write: the stub of a member class holds its `InnerClasses` flags, where an access modifier takes
     * precedence over the `public` that javac writes into the class flags of a `protected` member class. ArchUnit adds
     * `STATIC` and `FINAL` to the class flags of a record, which a top-level class takes its modifiers from. The stub does
     * not keep the synthetic flag, so `SYNTHETIC` is unknown.
     */
    private fun compiledModifier(
        aClass: PsiClass,
        modifier: ClassModifier,
    ): Boolean? = when (modifier) {
        ClassModifier.PUBLIC -> aClass.hasModifierProperty(PsiModifier.PUBLIC)
        ClassModifier.PROTECTED -> aClass.hasModifierProperty(PsiModifier.PROTECTED)
        ClassModifier.PRIVATE -> aClass.hasModifierProperty(PsiModifier.PRIVATE)
        ClassModifier.STATIC -> aClass.hasModifierProperty(PsiModifier.STATIC) || aClass.isTopLevelRecord
        ClassModifier.FINAL -> aClass.hasModifierProperty(PsiModifier.FINAL) || aClass.isTopLevelRecord
        ClassModifier.ABSTRACT -> aClass.hasModifierProperty(PsiModifier.ABSTRACT)
        ClassModifier.SYNTHETIC -> null
    }

    private val PsiClass.isTopLevelRecord: Boolean
        get() = isRecord && containingClass == null

    private fun PsiClass.hasExplicitModifier(modifier: String): Boolean = modifierList?.hasExplicitModifier(modifier) == true

    private val PsiClass.isTopLevelDeclaration: Boolean
        get() = containingClass == null && !isLocal

    /** Declared in a code block. Unlike `PsiUtil.isLocalClass`, a class declared inside a local class is a member class. */
    private val PsiClass.isLocal: Boolean
        get() = parent is PsiDeclarationStatement
}
