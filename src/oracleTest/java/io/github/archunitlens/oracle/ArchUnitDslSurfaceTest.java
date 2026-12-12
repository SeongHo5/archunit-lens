package io.github.archunitlens.oracle;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Compares small JARs compiled from inline sources, so it needs neither the network nor ArchUnit. */
public class ArchUnitDslSurfaceTest {
    private static final String CONDITIONS = "com.tngtech.archunit.lang.conditions";
    private static final String ELEMENTS = "com.tngtech.archunit.lang.syntax.elements";
    private static final String SYNTAX = "com.tngtech.archunit.lang.syntax";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void listsAddedRemovedAndChangedMethods() throws IOException {
        Path before = jar("1.0.0", source(CONDITIONS, "ArchConditions",
                "public final class ArchConditions {"
                        + " public static void dropped(String name) {}"
                        + " public static Object retyped() { return null; }"
                        + " public static void narrowed(java.util.List<?> values) {}"
                        + " public static void kept(int... values) {} }"));
        Path after = jar("1.1.0", source(CONDITIONS, "ArchConditions",
                "public final class ArchConditions {"
                        + " public static void haveAnyDependenciesThat(java.util.function.Predicate<? super String> p) {}"
                        + " public static String retyped() { return null; }"
                        + " public static void narrowed(java.util.List<String> values) {}"
                        + " public static void kept(int... values) {} }"));

        String report = compare(before, after);

        assertTrue(report, report.startsWith("# ArchUnit DSL surface: 1.0.0 to 1.1.0\n"));
        assertEquals(
                List.of("- `ArchConditions`: `public static void haveAnyDependenciesThat(Predicate<? super String>)`"),
                section(report, "Added"));
        assertEquals(List.of("- `ArchConditions`: `public static void dropped(String)`"), section(report, "Removed"));
        assertEquals(
                List.of(
                        "- `ArchConditions`: `public static void narrowed(List<?>)` -> `public static void narrowed(List<String>)`",
                        "- `ArchConditions`: `public static Object retyped()` -> `public static String retyped()`"),
                section(report, "Changed"));
    }

    @Test
    public void listsTypesWithTheirMethodsAndChangedSupertypes() throws IOException {
        String kept = source(ELEMENTS, "GivenClasses", "public interface GivenClasses { }");
        Path before = jar("1.0.0", kept, source(ELEMENTS, "Dropped", "public interface Dropped { void gone(); }"));
        Path after = jar("1.1.0",
                source(ELEMENTS, "GivenClasses", "public interface GivenClasses extends Runnable { }"),
                source(SYNTAX, "ArchRuleDefinition",
                        "public final class ArchRuleDefinition { public static final class Creator { public void all() {} } }"));

        String report = compare(before, after);

        assertEquals(
                List.of(
                        "- Type `public final class ArchRuleDefinition`",
                        "- Type `public static final class ArchRuleDefinition$Creator`",
                        "- `ArchRuleDefinition$Creator`: `public void all()`"),
                section(report, "Added"));
        assertEquals(
                List.of(
                        "- Type `public abstract interface Dropped`",
                        "- `Dropped`: `public abstract void gone()`"),
                section(report, "Removed"));
        assertEquals(
                List.of("- Type `public abstract interface GivenClasses` -> `public abstract interface GivenClasses extends Runnable`"),
                section(report, "Changed"));
    }

    @Test
    public void comparesOnlyTheVisibleDslSurface() throws IOException {
        Path before = jar("1.0.0", source(CONDITIONS, "ArchConditions", "public class ArchConditions { }"));
        Path after = jar("1.1.0",
                source(CONDITIONS, "ArchConditions",
                        "public class ArchConditions {"
                                + " protected void visible() {}"
                                + " void packagePrivate() {}"
                                + " private void hidden() {}"
                                + " static class Nested { public static class Inner { public void unreachable() {} } } }"),
                source(CONDITIONS, "Internal", "class Internal { public void unreachable() {} }"),
                source("com.tngtech.archunit.core.domain", "JavaClass", "public class JavaClass { public void other() {} }"));

        String report = compare(before, after);

        assertEquals(List.of("- `ArchConditions`: `protected void visible()`"), section(report, "Added"));
        assertEquals(List.of("None."), section(report, "Removed"));
        assertEquals(List.of("None."), section(report, "Changed"));
    }

    @Test
    public void keepsPackageNamesWhenOnlyThePackageChanged() throws IOException {
        Path before = jar("1.0.0", source(CONDITIONS, "ArchConditions",
                "public class ArchConditions { public java.util.Date at() { return null; } }"));
        Path after = jar("1.1.0", source(CONDITIONS, "ArchConditions",
                "public class ArchConditions { public java.sql.Date at() { return null; } }"));

        assertEquals(
                List.of("- `ArchConditions`: `public java.util.Date at()` -> `public java.sql.Date at()`"),
                section(compare(before, after), "Changed"));
    }

    @Test
    public void readsClassesWithoutInitializingThem() throws IOException {
        String property = "archunitlens.test.initialized";
        Path jar = jar("1.0.0", source(CONDITIONS, "ArchConditions",
                "public class ArchConditions { static { System.setProperty(\"" + property + "\", \"true\"); } }"));

        String report = compare(jar, jar);

        assertEquals(List.of("None."), section(report, "Changed"));
        assertFalse("The static initializer ran", Boolean.getBoolean(property));
    }

    @Test
    public void rejectsAJarWithoutDslTypes() throws IOException {
        Path jar = jar("1.0.0", source("com.example", "Other", "public class Other { }"));

        assertThrows(IllegalStateException.class, () -> ArchUnitDslSurface.read(jar));
    }

    private static String compare(Path before, Path after) throws IOException {
        return ArchUnitDslSurface.compare(ArchUnitDslSurface.read(before), ArchUnitDslSurface.read(after));
    }

    private static List<String> section(String report, String title) {
        return report.lines()
                .dropWhile(line -> !line.equals("## " + title))
                .skip(1)
                .takeWhile(line -> !line.startsWith("## "))
                .filter(line -> !line.isEmpty())
                .toList();
    }

    private static String source(String packageName, String typeName, String declaration) {
        return packageName + "/" + typeName + "\npackage " + packageName + "; " + declaration;
    }

    /** Each source starts with a line that holds its package and type name; see {@link #source}. */
    private Path jar(String version, String... sources) throws IOException {
        Path sourceRoot = temporaryFolder.newFolder().toPath();
        Path classes = temporaryFolder.newFolder().toPath();
        List<String> arguments = new ArrayList<>(List.of("-d", classes.toString()));
        for (String source : sources) {
            String[] headerAndText = source.split("\n", 2);
            Path file = sourceRoot.resolve(headerAndText[0] + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, headerAndText[1]);
            arguments.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, arguments.toArray(String[]::new)));

        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, version);
        Path jar = temporaryFolder.newFile().toPath();
        try (OutputStream out = Files.newOutputStream(jar);
             JarOutputStream jarOut = new JarOutputStream(out, manifest);
             Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                jarOut.putNextEntry(new JarEntry(classes.relativize(file).toString().replace('\\', '/')));
                Files.copy(file, jarOut);
                jarOut.closeEntry();
            }
        }
        return jar;
    }
}
