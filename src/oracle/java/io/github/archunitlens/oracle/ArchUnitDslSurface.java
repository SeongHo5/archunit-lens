package io.github.archunitlens.oracle;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compares the public DSL surface of two ArchUnit JARs and writes the differences as a Markdown report.
 *
 * <p>The surface consists of the public types of {@code ArchRuleDefinition}, {@code lang.syntax.elements}, and
 * {@code lang.conditions} with the public and protected methods they declare. Each JAR is read through its own class
 * loader, which sees neither the other JAR nor the class path of this program, and no class is initialized.
 *
 * <p>This class must not use ArchUnit types, so that its unit test runs without ArchUnit on the class path.
 */
public final class ArchUnitDslSurface {
    private static final String RULE_DEFINITION = "com.tngtech.archunit.lang.syntax.ArchRuleDefinition";
    private static final List<String> PACKAGE_PREFIXES =
            List.of("com.tngtech.archunit.lang.syntax.elements.", "com.tngtech.archunit.lang.conditions.");

    private final String version;
    private final Map<String, TypeSurface> types;

    private ArchUnitDslSurface(String version, Map<String, TypeSurface> types) {
        this.version = version;
        this.types = types;
    }

    /** The declaration of a type, and the declarations of its methods by name and erased parameter types. */
    private record TypeSurface(String declaration, Map<String, String> methods) {
    }

    /**
     * @param args JAR of the pinned version, JAR of the version to compare with, and the report file
     */
    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException("Usage: ArchUnitDslSurface <pinned JAR> <compared JAR> <report file>");
        }
        Path report = Path.of(args[2]);
        Files.createDirectories(report.toAbsolutePath().getParent());
        Files.writeString(report, compare(read(Path.of(args[0])), read(Path.of(args[1]))));
        System.out.println("ArchUnit DSL surface comparison: " + report);
    }

    static ArchUnitDslSurface read(Path jar) throws IOException {
        Map<String, TypeSurface> types = new TreeMap<>();
        try (JarFile jarFile = new JarFile(jar.toFile());
             URLClassLoader loader =
                     new URLClassLoader(new URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            for (String className : dslClassNames(jarFile)) {
                Class<?> type = Class.forName(className, false, loader);
                if (isPublic(type)) {
                    types.put(className, new TypeSurface(typeDeclaration(type), methodDeclarations(type)));
                }
            }
            if (types.isEmpty()) {
                throw new IllegalStateException("No public ArchUnit DSL type found in " + jar);
            }
            return new ArchUnitDslSurface(version(jarFile), types);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Cannot read the DSL types of " + jar, e);
        }
    }

    private static List<String> dslClassNames(JarFile jar) {
        return jar.stream()
                .map(entry -> entry.getName())
                .filter(name -> name.endsWith(".class"))
                .map(name -> name.substring(0, name.length() - ".class".length()).replace('/', '.'))
                .filter(name -> name.equals(RULE_DEFINITION) || name.startsWith(RULE_DEFINITION + "$")
                        || PACKAGE_PREFIXES.stream().anyMatch(name::startsWith))
                .collect(Collectors.toList());
    }

    private static String version(JarFile jar) throws IOException {
        String version = jar.getManifest() == null
                ? null : jar.getManifest().getMainAttributes().getValue("Implementation-Version");
        return version == null ? new File(jar.getName()).getName() : version;
    }

    private static boolean isPublic(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getEnclosingClass()) {
            if (!Modifier.isPublic(current.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    private static String typeDeclaration(Class<?> type) {
        String superclass = type.getGenericSuperclass() == null || type.getSuperclass() == Object.class
                ? "" : " extends " + type.getGenericSuperclass().getTypeName();
        String interfaces = Arrays.stream(type.getGenericInterfaces())
                .map(implemented -> implemented.getTypeName())
                .collect(Collectors.joining(", "));
        String inherits = type.isInterface() ? " extends " : " implements ";
        return type.toGenericString() + superclass + (interfaces.isEmpty() ? "" : inherits + interfaces);
    }

    private static Map<String, String> methodDeclarations(Class<?> type) {
        Map<String, String> methods = new TreeMap<>();
        for (Method method : type.getDeclaredMethods()) {
            boolean visible = Modifier.isPublic(method.getModifiers()) || Modifier.isProtected(method.getModifiers());
            if (visible && !method.isSynthetic()) {
                String parameters = Arrays.stream(method.getParameterTypes())
                        .map(Class::getTypeName)
                        .collect(Collectors.joining(", ", "(", ")"));
                String owner = type.getTypeName() + ".";
                methods.put(method.getName() + parameters,
                        method.toGenericString().replace(owner + method.getName() + "(", method.getName() + "("));
            }
        }
        return methods;
    }

    static String compare(ArchUnitDslSurface pinned, ArchUnitDslSurface compared) {
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        TreeSet<String> typeNames = new TreeSet<>(pinned.types.keySet());
        typeNames.addAll(compared.types.keySet());
        for (String typeName : typeNames) {
            TypeSurface before = pinned.types.get(typeName);
            TypeSurface after = compared.types.get(typeName);
            if (before == null) {
                added.add(typeEntry(after));
                addMethodEntries(added, typeName, after);
            } else if (after == null) {
                removed.add(typeEntry(before));
                addMethodEntries(removed, typeName, before);
            } else {
                if (!before.declaration().equals(after.declaration())) {
                    changed.add("- Type " + change(before.declaration(), after.declaration()));
                }
                compareMethods(typeName, before.methods(), after.methods(), added, removed, changed);
            }
        }

        List<String> lines = new ArrayList<>();
        lines.add("# ArchUnit DSL surface: " + pinned.version + " to " + compared.version);
        lines.add("");
        lines.add("Public types of `ArchRuleDefinition`, `lang.syntax.elements`, and `lang.conditions`, and the public "
                + "and protected methods they declare. Only signatures are compared: read the ArchUnit release notes "
                + "for changed behavior. A method with other parameter types is listed as removed and added.");
        lines.add("");
        lines.add("| Added | Removed | Changed |");
        lines.add("| ---: | ---: | ---: |");
        lines.add("| " + added.size() + " | " + removed.size() + " | " + changed.size() + " |");
        addSection(lines, "Added", added);
        addSection(lines, "Removed", removed);
        addSection(lines, "Changed", changed);
        return String.join("\n", lines) + "\n";
    }

    private static void compareMethods(
            String typeName,
            Map<String, String> before,
            Map<String, String> after,
            List<String> added,
            List<String> removed,
            List<String> changed
    ) {
        after.forEach((signature, declaration) -> {
            String previous = before.get(signature);
            if (previous == null) {
                added.add(methodEntry(typeName, code(declaration)));
            } else if (!previous.equals(declaration)) {
                changed.add(methodEntry(typeName, change(previous, declaration)));
            }
        });
        before.forEach((signature, declaration) -> {
            if (!after.containsKey(signature)) {
                removed.add(methodEntry(typeName, code(declaration)));
            }
        });
    }

    private static void addSection(List<String> lines, String title, List<String> entries) {
        lines.add("");
        lines.add("## " + title);
        lines.add("");
        lines.addAll(entries.isEmpty() ? List.of("None.") : entries);
    }

    private static void addMethodEntries(List<String> entries, String typeName, TypeSurface type) {
        type.methods().values().forEach(declaration -> entries.add(methodEntry(typeName, code(declaration))));
    }

    private static String typeEntry(TypeSurface type) {
        return "- Type " + code(type.declaration());
    }

    private static String methodEntry(String typeName, String text) {
        return "- `" + simpleNames(typeName) + "`: " + text;
    }

    private static String code(String declaration) {
        return "`" + simpleNames(declaration) + "`";
    }

    /** Keeps the qualified names when the two declarations differ only in a package name. */
    private static String change(String before, String after) {
        boolean sameSimpleNames = simpleNames(before).equals(simpleNames(after));
        return Stream.of(before, after)
                .map(declaration -> sameSimpleNames ? "`" + declaration + "`" : code(declaration))
                .collect(Collectors.joining(" -> "));
    }

    private static String simpleNames(String declaration) {
        return declaration.replaceAll("\\b(?:[a-z]\\w*\\.)+(?=[A-Z])", "");
    }
}
