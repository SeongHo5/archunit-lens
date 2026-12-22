package io.github.archunitlens.testing

import com.intellij.testFramework.fixtures.CodeInsightTestFixture

/**
 * Adds source stubs of the JDK types named by [qualifiedNames] to a fixture whose project has no SDK. A stub lies at the
 * path of its package, because a class elsewhere is found by its qualified name but not by its simple name, so that
 * `String` and `java.lang.String` would not be the same type. A test that needs more than a few members of a type uses
 * `RealJdkProjectDescriptor` instead.
 */
fun CodeInsightTestFixture.addJdkStubs(vararg qualifiedNames: String) {
    qualifiedNames.forEach { qualifiedName ->
        addFileToProject(jdkStubPath(qualifiedName), jdkStubSource(qualifiedName))
    }
}

/** The path of the stub of [qualifiedName] below a source root. */
fun jdkStubPath(qualifiedName: String): String = "${qualifiedName.replace('.', '/')}.java"

/** The source of the stub of [qualifiedName]. */
fun jdkStubSource(qualifiedName: String): String = "package ${qualifiedName.substringBeforeLast('.')}; ${JDK_STUBS.getValue(qualifiedName)}"

/** The boxes of the primitive types, without which no primitive value is assignable to `Object`. */
val BOX_TYPES: Array<String> = arrayOf("Boolean", "Byte", "Character", "Double", "Float", "Integer", "Long", "Short")
    .map { "java.lang.$it" }
    .toTypedArray()

private val JDK_STUBS: Map<String, String> = mapOf(
    "java.io.PrintStream" to "public class PrintStream { public void println() {} public void println(String value) {} }",
    "java.lang.Comparable" to "public interface Comparable<T> {}",
    "java.lang.Deprecated" to "public @interface Deprecated {}",
    "java.lang.Exception" to "public class Exception extends Throwable { public Exception() {} public Exception(String message) {} }",
    "java.lang.Number" to "public abstract class Number {}",
    "java.lang.Object" to "public class Object {}",
    "java.lang.Override" to "public @interface Override {}",
    "java.lang.Runnable" to "public interface Runnable { void run(); }",
    "java.lang.RuntimeException" to "public class RuntimeException extends Exception {}",
    "java.lang.String" to "public final class String {}",
    "java.lang.System" to "public final class System { public static java.io.PrintStream out; public static java.io.PrintStream err; " +
        "public static String lineSeparator() { return \"\"; } }",
    "java.lang.Throwable" to "public class Throwable { public void printStackTrace() {} }",
    "java.util.List" to "public interface List<E> {}",
) + BOX_TYPES.associateWith { "public final class ${it.substringAfterLast('.')} {}" }
