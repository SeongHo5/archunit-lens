package io.github.archunitlens.oracle;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.PackageMatcher;
import com.tngtech.archunit.core.domain.properties.HasOwner;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import com.tngtech.archunit.library.Architectures.OnionArchitecture;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Generates the expected values of the ArchUnit oracle differential tests.
 *
 * <p>Every scenario directory of the corpus is compiled with {@code javac}, imported with the real
 * {@link ClassFileImporter}, and evaluated against the {@code @ArchTest static final} fields of its
 * {@value #RULES_FILE_NAME} that are declared as {@link ArchRule}, {@link LayeredArchitecture}, or
 * {@link OnionArchitecture}. All of them are initialized before the first one is evaluated, as in a test run. The packages of the {@code @AnalyzeClasses} annotation of that file are imported; with an
 * empty one, as in most scenarios, every class. The result is one {@code (scenario, rule, class, violated)} line per rule
 * and compiled class, also for a class that is not imported, because ArchUnit can report a dependency of such a class. The
 * IntelliJ fixture tests compare it with the warnings ArchUnit Lens reports for the same sources. A rule whose {@code that()} clause selects no class also gets an
 * {@value #EMPTY_SHOULD_MARKER} line, so that the comparison can tell it from a rule that passes. A rule that ArchUnit
 * cannot evaluate, because {@code theClass(...)} or {@code noClass(...)} names a class that is not imported, blames no
 * class either and gets a {@value #RULE_ERROR_MARKER} line with the message of the exception. A layer that ArchUnit reports
 * as empty ({@code Layer 'X' is empty}) blames no class either and gets an {@value #EMPTY_LAYER_MARKER} line. Every
 * identifier of {@value #PACKAGE_IDENTIFIERS_FILE} gets a {@value #PACKAGE_IDENTIFIER_MARKER} line with the result
 * of {@link PackageMatcher#of(String)}. The identifiers that {@link PackagePatternCases} generates get a
 * {@value #GENERATED_PACKAGE_PATTERN_MARKER} line with the same result and, when {@code PackageMatcher.of} accepts
 * them, one {@value #GENERATED_PACKAGE_MATCH_MARKER} line per generated package name with the result of
 * {@link PackageMatcher#matches(String)}. Every class file location of {@value #IMPORT_OPTION_LOCATIONS_FILE} gets
 * one {@value #IMPORT_OPTION_MARKER} line per built-in {@link ImportOption} class with the result of
 * {@link ImportOption#includes(Location)}.
 *
 * <p>Every rule of a scenario also gets one {@value #RULE_DESCRIPTION_MARKER} line with ArchUnit's rule description,
 * {@link ArchRule#getDescription()}, as the field declares it: with {@code , because <reason>} when the rule calls
 * {@code because(...)}, and replaced by the text of {@code as(...)}. ArchUnit separates the lines of a layer rule's
 * description with the line separator of the platform, which is written as a line feed. Every violation event of a rule gets one
 * {@value #VIOLATION_MESSAGE_MARKER} line with the class it is attributed to and the description of the event, as
 * {@code EvaluationResult.handleViolations} passes it, sorted. The source location of an event, such as
 * {@code (Service.java:12)} or {@code (Service.java:0)} for a class, keeps the file name and drops the line number,
 * which depends on the line layout of the scenario source rather than on ArchUnit's wording; messages of a class that
 * are then equal are written once. Both texts are quoted;
 * a backslash, a tab, a line feed, and a carriage return in them are written as {@code \\}, {@code \t},
 * {@code \n}, and {@code \r}.
 *
 * <p>A scenario whose {@value #RULES_FILE_NAME} starts a line with {@code // Requires javac <version>} uses
 * language features older compilers reject. A javac below that version skips it and writes one
 * {@value #REQUIRES_JAVAC_MARKER} line instead of its verdicts.
 *
 * <p>This program runs on the isolated {@code oracle} source set classpath. It must stay free of IntelliJ
 * Platform and plugin classes, and ArchUnit must never move from here to a plugin classpath.
 */
public final class ArchUnitOracle {
    static final String RULES_FILE_NAME = "ArchitectureRules.java";
    static final String EMPTY_SHOULD_MARKER = "empty-should";
    static final String EMPTY_LAYER_MARKER = "empty-layer";
    static final String PACKAGE_IDENTIFIER_MARKER = "package-identifier";
    static final String PACKAGE_IDENTIFIERS_FILE = "package-identifiers.txt";
    static final String REQUIRES_JAVAC_MARKER = "requires-javac";
    private static final Pattern REQUIRES_JAVAC = Pattern.compile("^// Requires javac (\\d+)\\b", Pattern.MULTILINE);
    static final String GENERATED_PACKAGE_SEED_MARKER = "generated-package-seed";
    static final String GENERATED_PACKAGE_PATTERN_MARKER = "generated-package-pattern";
    static final String GENERATED_PACKAGE_MATCH_MARKER = "generated-package-match";
    static final String IMPORT_OPTION_MARKER = "import-option";
    static final String IMPORT_OPTION_LOCATIONS_FILE = "import-option-locations.txt";
    static final String RULE_DESCRIPTION_MARKER = "rule-description";
    static final String VIOLATION_MESSAGE_MARKER = "violation-message";
    static final String RULE_ERROR_MARKER = "rule-error";
    private static final Set<Class<?>> RULE_TYPES = Set.of(ArchRule.class, LayeredArchitecture.class, OnionArchitecture.class);
    private static final Pattern EMPTY_LAYER = Pattern.compile("Layer '(.*)' is empty");
    /** A source location of a violation event, {@code (File.java:line)}; the line number is dropped. */
    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\(([^()\\s]+\\.java):\\d+\\)");
    private static final String SCENARIOS_DIRECTORY = "scenarios";
    private static final String SUPPORT_DIRECTORY = "support";
    private static final String ARCH_TEST_ANNOTATION = "com.tngtech.archunit.junit.ArchTest";
    private static final String ANALYZE_CLASSES_ANNOTATION = "com.tngtech.archunit.junit.AnalyzeClasses";

    private ArchUnitOracle() {
    }

    /**
     * @param args corpus directory, verdict output file, and a work directory for compiled classes
     */
    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException("Usage: ArchUnitOracle <corpus directory> <verdict file> <work directory>");
        }
        Path corpus = Path.of(args[0]);
        Path verdictFile = Path.of(args[1]);
        Path workDirectory = Path.of(args[2]);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("The ArchUnit oracle needs a JDK with javac, but none is available");
        }
        List<Path> supportSources = javaSources(corpus.resolve(SUPPORT_DIRECTORY));
        List<Path> scenarios = scenarioDirectories(corpus.resolve(SCENARIOS_DIRECTORY));
        if (scenarios.isEmpty()) {
            throw new IllegalStateException("No scenario with " + RULES_FILE_NAME + " found under " + corpus);
        }
        verifyEverySourceBelongsToOneScenario(corpus.resolve(SCENARIOS_DIRECTORY), scenarios);

        List<String> lines = new ArrayList<>();
        lines.add("# ArchUnit oracle verdicts. Generated from " + SCENARIOS_DIRECTORY + "/; do not edit.");
        lines.add("# archunit=" + ArchRule.class.getPackage().getImplementationVersion()
                + " javac=" + System.getProperty("java.version"));
        lines.add("# scenario\trule\tclass\tviolated, or " + EMPTY_SHOULD_MARKER + "\tscenario\trule, or "
                + EMPTY_LAYER_MARKER + "\tscenario\trule\t\"layer\", or " + PACKAGE_IDENTIFIER_MARKER + "\t\"identifier\"\taccepted, or " + PACKAGE_IDENTIFIER_MARKER
                + "\t\"identifier\"\trejected\tdetail, or " + GENERATED_PACKAGE_PATTERN_MARKER
                + "\tindex\t\"identifier\"\taccepted or rejected\tdetail, or " + GENERATED_PACKAGE_MATCH_MARKER
                + "\tindex\t\"package\"\tmatches, or " + IMPORT_OPTION_MARKER + "\t\"location\"\toption\tincludes, or "
                + RULE_DESCRIPTION_MARKER + "\tscenario\trule\t\"description\", or " + VIOLATION_MESSAGE_MARKER
                + "\tscenario\trule\tclass\t\"message\", or " + RULE_ERROR_MARKER + "\tscenario\trule\t\"message\"");
        int ruleCount = 0;
        int verdictCount = 0;
        for (Path scenario : scenarios) {
            String id = scenarioId(corpus.resolve(SCENARIOS_DIRECTORY), scenario);
            OptionalInt requiredJavac = requiredJavacVersion(scenario.resolve(RULES_FILE_NAME));
            if (requiredJavac.isPresent() && Runtime.version().feature() < requiredJavac.getAsInt()) {
                lines.add(String.join("\t", REQUIRES_JAVAC_MARKER, id, Integer.toString(requiredJavac.getAsInt())));
                continue;
            }
            Set<String> emptyShouldRules = new TreeSet<>();
            List<String> wording = new ArrayList<>();
            Map<String, Map<String, Boolean>> verdicts =
                    evaluate(compiler, id, scenario, supportSources, workDirectory.resolve(id), emptyShouldRules, wording);
            ruleCount += verdicts.size();
            for (Map.Entry<String, Map<String, Boolean>> rule : verdicts.entrySet()) {
                verdictCount += rule.getValue().size();
                rule.getValue().forEach((className, violated) ->
                        lines.add(String.join("\t", id, rule.getKey(), className, violated.toString())));
            }
            emptyShouldRules.forEach(rule -> lines.add(String.join("\t", EMPTY_SHOULD_MARKER, id, rule)));
            lines.addAll(wording);
        }
        List<String> packageIdentifiers = packageIdentifiers(corpus.resolve(PACKAGE_IDENTIFIERS_FILE));
        packageIdentifiers.forEach(identifier -> lines.add(packageIdentifierVerdict(identifier)));
        lines.addAll(generatedPackagePatternVerdicts(PackagePatternCases.generate()));
        for (String location : quotedLines(corpus.resolve(IMPORT_OPTION_LOCATIONS_FILE))) {
            lines.addAll(importOptionVerdicts(location));
        }
        Files.createDirectories(verdictFile.toAbsolutePath().getParent());
        Files.write(verdictFile, lines, StandardCharsets.UTF_8);
        System.out.printf(
                Locale.ROOT,
                "ArchUnit oracle: %d scenarios, %d rules, %d verdicts, %d package identifiers, %d generated package"
                        + " identifiers -> %s%n",
                scenarios.size(), ruleCount, verdictCount, packageIdentifiers.size(), PackagePatternCases.PATTERN_COUNT,
                verdictFile);
    }

    /** Reads the quoted identifiers of {@value #PACKAGE_IDENTIFIERS_FILE}, skipping comments and blank lines. */
    static List<String> packageIdentifiers(Path file) throws IOException {
        return quotedLines(file);
    }

    /** Reads the values between double quotes, one per line, skipping comments and blank lines. */
    static List<String> quotedLines(Path file) throws IOException {
        List<String> values = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            if (line.length() < 2 || !line.startsWith("\"") || !line.endsWith("\"")) {
                throw new IllegalStateException(file + ": expected a value between double quotes, got: " + line);
            }
            values.add(line.substring(1, line.length() - 1));
        }
        return values;
    }

    /**
     * Records, for the class file location {@code location}, what each {@code ImportOption} class that ArchUnit Lens
     * applies statically decides: {@code ImportOption.includes(Location.of(URI))}, as the importer calls it for every
     * class file it finds.
     */
    static List<String> importOptionVerdicts(String location) {
        Location parsed = Location.of(URI.create(location));
        List<ImportOption> options = List.of(
                new ImportOption.DoNotIncludeTests(),
                new ImportOption.OnlyIncludeTests(),
                new ImportOption.DoNotIncludeGradleTestFixtures(),
                new ImportOption.DoNotIncludeJars(),
                new ImportOption.DoNotIncludeArchives(),
                new ImportOption.DoNotIncludePackageInfos());
        List<String> lines = new ArrayList<>();
        for (ImportOption option : options) {
            lines.add(String.join("\t", IMPORT_OPTION_MARKER, quoted(location), option.getClass().getSimpleName(),
                    Boolean.toString(option.includes(parsed))));
        }
        return lines;
    }

    /**
     * Passes {@code identifier} to {@link PackageMatcher#of(String)}, which validates it and compiles the regular
     * expression it converts it to. A rejected identifier gets the exception detail; for a regular expression that
     * does not compile, the description without the index and the pattern.
     */
    static String packageIdentifierVerdict(String identifier) {
        return String.join("\t", PACKAGE_IDENTIFIER_MARKER, packageIdentifierResult(identifier));
    }

    /**
     * Records the result of {@link PackageMatcher#of(String)} for every generated identifier, numbered by its index,
     * and the result of {@link PackageMatcher#matches(String)} for each package name of an accepted identifier.
     */
    static List<String> generatedPackagePatternVerdicts(List<PackagePatternCases.Case> cases) {
        List<String> lines = new ArrayList<>();
        lines.add(String.join("\t", GENERATED_PACKAGE_SEED_MARKER, Long.toString(PackagePatternCases.SEED)));
        for (int index = 0; index < cases.size(); index++) {
            PackagePatternCases.Case generated = cases.get(index);
            String caseIndex = Integer.toString(index);
            String result = packageIdentifierResult(generated.pattern());
            lines.add(String.join("\t", GENERATED_PACKAGE_PATTERN_MARKER, caseIndex, result));
            if (!result.endsWith("\taccepted")) {
                continue;
            }
            PackageMatcher matcher = PackageMatcher.of(generated.pattern());
            for (String packageName : generated.packageNames()) {
                lines.add(String.join("\t", GENERATED_PACKAGE_MATCH_MARKER, caseIndex, quoted(packageName),
                        Boolean.toString(matcher.matches(packageName))));
            }
        }
        return lines;
    }

    /** {@code "identifier"<TAB>accepted}, or {@code "identifier"<TAB>rejected<TAB>detail} when {@code PackageMatcher.of} throws. */
    private static String packageIdentifierResult(String identifier) {
        String quoted = quoted(identifier);
        try {
            PackageMatcher.of(identifier);
            return String.join("\t", quoted, "accepted");
        } catch (PatternSyntaxException e) {
            return rejected(quoted, e.getDescription());
        } catch (IllegalArgumentException e) {
            return rejected(quoted, e.getMessage());
        }
    }

    private static String quoted(String value) {
        if (value.contains("\t") || value.contains("\n") || value.contains("\r")) {
            throw new IllegalStateException("Value does not fit one verdict line: " + value);
        }
        return "\"" + value + "\"";
    }

    /**
     * Quotes {@code text} for one verdict line: a backslash, a tab, a line feed, and a carriage return are written as
     * {@code \\}, {@code \t}, {@code \n}, and {@code \r}.
     */
    static String escapedQuoted(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    /** Drops the line number of every source location {@code (File.java:line)} in a violation message. */
    static String withoutLineNumbers(String message) {
        return SOURCE_LOCATION.matcher(message).replaceAll("($1)");
    }

    private static String rejected(String quotedIdentifier, String detail) {
        if (detail.contains("\t") || detail.contains("\n")) {
            throw new IllegalStateException("Detail for " + quotedIdentifier + " does not fit one verdict line: " + detail);
        }
        return String.join("\t", quotedIdentifier, "rejected", detail);
    }

    private static Map<String, Map<String, Boolean>> evaluate(
            JavaCompiler compiler, String id, Path scenario, List<Path> supportSources, Path work,
            Set<String> emptyShouldRules, List<String> wording) throws IOException {
        List<Path> ruleSources = new ArrayList<>(supportSources);
        ruleSources.add(scenario.resolve(RULES_FILE_NAME));
        List<Path> targetSources = javaSources(scenario).stream()
                .filter(source -> !source.getFileName().toString().equals(RULES_FILE_NAME))
                .collect(Collectors.toList());
        if (targetSources.isEmpty()) {
            throw new IllegalStateException("Scenario " + id + " has no target Java source next to " + RULES_FILE_NAME);
        }

        // Target classes are compiled without ArchUnit and kept apart from the rule classes, so that the
        // importer sees exactly what a production source set would contain.
        deleteRecursively(work);
        Path targetClasses = Files.createDirectories(work.resolve("classes"));
        Path ruleClasses = Files.createDirectories(work.resolve("rules"));
        // An empty class path entry means the working directory to javac, so the still empty output
        // directory stands in for "no class path".
        compile(compiler, id, targetSources, targetClasses, targetClasses.toString());
        compile(compiler, id, ruleSources, ruleClasses,
                targetClasses + System.getProperty("path.separator") + System.getProperty("java.class.path"));

        JavaClasses compiled = new ClassFileImporter().importPath(targetClasses);
        Set<String> classNames = compiled.stream().map(JavaClass::getName).collect(Collectors.toCollection(TreeSet::new));
        if (classNames.isEmpty()) {
            throw new IllegalStateException("Scenario " + id + " compiled to no importable class");
        }

        Map<String, Map<String, Boolean>> verdicts = new TreeMap<>();
        URL[] classPath = {ruleClasses.toUri().toURL(), targetClasses.toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(classPath, ArchUnitOracle.class.getClassLoader())) {
            Set<String> packages = analyzedPackages(id, loader, ruleClasses);
            JavaClasses imported = packages.contains("") ? compiled : importPackages(id, packages, targetClasses);
            for (Map.Entry<String, ArchRule> rule : archRules(id, loader, ruleClasses).entrySet()) {
                Map<String, Set<String>> messagesByClass = new TreeMap<>();
                // The verdicts need allowEmptyShould(true), which changes an onionArchitecture() rule itself.
                AsDeclared declared = AsDeclared.of(rule.getValue(), imported);
                Optional<String> error = missingClassError(rule.getValue(), imported);
                error.ifPresent(message ->
                        wording.add(String.join("\t", RULE_ERROR_MARKER, id, rule.getKey(), escapedQuoted(message))));
                Set<String> violating = error.isPresent()
                        ? Set.of()
                        : violatingClasses(id, rule.getKey(), rule.getValue(), imported, classNames, messagesByClass);
                wording.add(String.join("\t", RULE_DESCRIPTION_MARKER, id, rule.getKey(),
                        escapedQuoted(declared.description())));
                messagesByClass.forEach((className, messages) -> messages.forEach(message ->
                        wording.add(String.join("\t", VIOLATION_MESSAGE_MARKER, id, rule.getKey(), className,
                                escapedQuoted(message)))));
                if (error.isEmpty() && declared.selectsNoClass()) {
                    emptyShouldRules.add(rule.getKey());
                } else if (error.isEmpty()) {
                    declared.emptyLayers().forEach(layer ->
                            wording.add(String.join("\t", EMPTY_LAYER_MARKER, id, rule.getKey(), escapedQuoted(layer))));
                }
                Map<String, Boolean> byClass = new TreeMap<>();
                classNames.forEach(className -> byClass.put(className, violating.contains(className)));
                verdicts.put(rule.getKey(), byClass);
            }
        }
        if (verdicts.isEmpty()) {
            throw new IllegalStateException(
                    "Scenario " + id + " declares no @ArchTest static final ArchRule field in " + RULES_FILE_NAME);
        }
        return verdicts;
    }

    /**
     * The message of the exception with which ArchUnit fails {@code rule} as a whole because it names one class that is
     * not among the {@code imported} classes: {@link JavaClasses#get(String)} throws it before any condition is checked.
     */
    private static Optional<String> missingClassError(ArchRule rule, JavaClasses imported) {
        try {
            rule.allowEmptyShould(true).evaluate(imported);
            return Optional.empty();
        } catch (IllegalArgumentException missing) {
            if (missing.getMessage() == null || !missing.getMessage().contains("do not contain")) {
                throw missing;
            }
            return Optional.of(missing.getMessage());
        }
    }

    private static Set<String> violatingClasses(
            String id, String ruleName, ArchRule rule, JavaClasses imported, Set<String> classNames,
            Map<String, Set<String>> messagesByClass) {
        // A rule that selects no class fails as a whole in ArchUnit and blames no class, so it has no
        // per-class verdict. Allowing the empty should keeps such rules comparable. For a layer rule it is
        // withOptionalLayers(true): the violation "Layer 'X' is empty", which blames no class either, is recorded apart.
        EvaluationResult result = rule.allowEmptyShould(true).evaluate(imported);
        Set<String> violating = new TreeSet<>();
        result.handleViolations((Collection<Object> objects, String message) ->
                objects.forEach(object -> {
                    String className = owningClass(object).getName();
                    violating.add(className);
                    messagesByClass.computeIfAbsent(className, ignored -> new TreeSet<>()).add(withoutLineNumbers(message));
                }));
        if (result.hasViolation() == violating.isEmpty()) {
            throw new IllegalStateException(
                    "Scenario " + id + ", rule " + ruleName + ": violations could not be attributed to classes: "
                            + result.getFailureReport().getDetails());
        }
        violating.forEach(className -> {
            if (!classNames.contains(className)) {
                throw new IllegalStateException(
                        "Scenario " + id + ", rule " + ruleName + ": violation in " + className + ", which is no target class");
            }
        });
        return violating;
    }

    /**
     * What ArchUnit tells about a rule as its field declares it, while the verdicts are computed with the empty should
     * allowed: its description, whether ArchUnit fails it as a whole because nothing reaches its should clause, and the
     * layers that ArchUnit reports as empty, which the empty should makes optional.
     */
    private record AsDeclared(String description, boolean selectsNoClass, Set<String> emptyLayers) {
        static AsDeclared of(ArchRule rule, JavaClasses imported) {
            String description = rule.getDescription().replace(System.lineSeparator(), "\n");
            Set<String> layers = new TreeSet<>();
            try {
                for (String detail : rule.evaluate(imported).getFailureReport().getDetails()) {
                    Matcher matcher = EMPTY_LAYER.matcher(detail);
                    if (matcher.matches()) {
                        layers.add(matcher.group(1));
                    }
                }
            } catch (AssertionError emptyShould) {
                return new AsDeclared(description, true, Set.of());
            } catch (IllegalArgumentException missingClass) {
                // missingClassError reads the exception from the rule that the verdicts are computed with.
                return new AsDeclared(description, false, Set.of());
            }
            return new AsDeclared(description, false, layers);
        }
    }

    /** Maps the object an ArchUnit violation is reported for to the class it originates from. */
    private static JavaClass owningClass(Object violatingObject) {
        if (violatingObject instanceof JavaClass) {
            return (JavaClass) violatingObject;
        }
        if (violatingObject instanceof Dependency) {
            return ((Dependency) violatingObject).getOriginClass();
        }
        if (violatingObject instanceof HasOwner) {
            return owningClass(((HasOwner<?>) violatingObject).getOwner());
        }
        throw new IllegalStateException("Cannot attribute a violation of " + violatingObject.getClass().getName()
                + " to a class: " + violatingObject);
    }

    /** The packages that the {@code @AnalyzeClasses} annotations of the rule classes name; an empty one stands for all. */
    private static Set<String> analyzedPackages(String id, ClassLoader loader, Path ruleClasses) throws IOException {
        Set<String> packages = new TreeSet<>();
        for (String className : classNames(ruleClasses)) {
            try {
                for (Annotation annotation : Class.forName(className, false, loader).getAnnotations()) {
                    if (annotation.annotationType().getName().equals(ANALYZE_CLASSES_ANNOTATION)) {
                        Object names = annotation.annotationType().getMethod("packages").invoke(annotation);
                        packages.addAll(List.of((String[]) names));
                    }
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Scenario " + id + ": cannot read the scope of " + className, e);
            }
        }
        if (packages.isEmpty()) {
            throw new IllegalStateException("Scenario " + id + " declares no packages in @AnalyzeClasses");
        }
        return packages;
    }

    /**
     * Imports {@code packages} as a test does, from the class path: ArchUnit reads it from the context class loader, also to
     * resolve the classes that the imported ones refer to and that are not in {@code packages}.
     */
    private static JavaClasses importPackages(String id, Set<String> packages, Path targetClasses) throws IOException {
        Thread thread = Thread.currentThread();
        ClassLoader contextClassLoader = thread.getContextClassLoader();
        URL[] classPath = {targetClasses.toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(classPath, contextClassLoader)) {
            thread.setContextClassLoader(loader);
            JavaClasses imported = new ClassFileImporter().importPackages(packages);
            if (imported.isEmpty()) {
                throw new IllegalStateException("Scenario " + id + " has no class in " + packages);
            }
            return imported;
        } finally {
            thread.setContextClassLoader(contextClassLoader);
        }
    }

    private static Map<String, ArchRule> archRules(String id, ClassLoader loader, Path ruleClasses) throws IOException {
        Map<String, ArchRule> rules = new TreeMap<>();
        for (String className : classNames(ruleClasses)) {
            Class<?> ruleClass;
            try {
                ruleClass = Class.forName(className, false, loader);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Scenario " + id + ": cannot load compiled rule class " + className, e);
            }
            for (Field field : ruleClass.getDeclaredFields()) {
                if (!isArchTestRule(field)) {
                    continue;
                }
                ArchRule rule;
                try {
                    field.setAccessible(true);
                    rule = (ArchRule) field.get(null);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("Scenario " + id + ": cannot read rule field " + field.getName(), e);
                } catch (ExceptionInInitializerError e) {
                    // ArchUnit validates some rules while they are built. Such a rule has no verdict to compare.
                    throw new IllegalStateException(
                            "Scenario " + id + ": ArchUnit rejected a rule of " + className + ": " + e.getCause(), e);
                }
                if (rules.put(field.getName(), rule) != null) {
                    throw new IllegalStateException("Scenario " + id + ": duplicate rule name " + field.getName());
                }
            }
        }
        return rules;
    }

    private static boolean isArchTestRule(Field field) {
        int modifiers = field.getModifiers();
        return Modifier.isStatic(modifiers)
                && Modifier.isFinal(modifiers)
                && RULE_TYPES.contains(field.getType())
                && Arrays.stream(field.getAnnotations())
                        .anyMatch(annotation -> annotation.annotationType().getName().equals(ARCH_TEST_ANNOTATION));
    }

    private static void compile(JavaCompiler compiler, String id, List<Path> sources, Path output, String classPath)
            throws IOException {
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            List<String> options = List.of(
                    "-d", output.toString(),
                    "-classpath", classPath,
                    "-sourcepath", "",
                    "-proc:none",
                    "-Xlint:none");
            boolean compiled = compiler
                    .getTask(null, files, diagnostics, options, null, files.getJavaFileObjectsFromPaths(sources))
                    .call();
            if (!compiled) {
                throw new IllegalStateException("javac failed for scenario " + id + ":\n" + diagnostics.getDiagnostics().stream()
                        .map(diagnostic -> diagnostic.toString())
                        .collect(Collectors.joining("\n")));
            }
        }
    }

    private static List<Path> scenarioDirectories(Path scenariosRoot) throws IOException {
        if (!Files.isDirectory(scenariosRoot)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(scenariosRoot)) {
            return paths.filter(path -> path.getFileName().toString().equals(RULES_FILE_NAME))
                    .map(Path::getParent)
                    .sorted(Comparator.comparing(path -> scenarioId(scenariosRoot, path)))
                    .collect(Collectors.toList());
        }
    }

    /**
     * Fails for a source that no scenario would compile, such as one next to a misnamed rules file, and
     * for a scenario nested in another one, whose sources would be compiled twice.
     */
    private static void verifyEverySourceBelongsToOneScenario(Path scenariosRoot, List<Path> scenarios) throws IOException {
        for (Path source : javaSources(scenariosRoot)) {
            long owners = scenarios.stream().filter(source::startsWith).count();
            if (owners != 1) {
                throw new IllegalStateException(scenariosRoot.relativize(source) + " belongs to " + owners
                        + " scenarios; every source must be in exactly one directory with " + RULES_FILE_NAME);
            }
        }
    }

    private static OptionalInt requiredJavacVersion(Path rulesFile) throws IOException {
        Matcher matcher = REQUIRES_JAVAC.matcher(Files.readString(rulesFile, StandardCharsets.UTF_8));
        return matcher.find() ? OptionalInt.of(Integer.parseInt(matcher.group(1))) : OptionalInt.empty();
    }

    private static String scenarioId(Path scenariosRoot, Path scenario) {
        return scenariosRoot.relativize(scenario).toString().replace('\\', '/');
    }

    private static List<Path> javaSources(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    private static List<String> classNames(Path classesDirectory) throws IOException {
        try (Stream<Path> paths = Files.walk(classesDirectory)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".class"))
                    .map(path -> classesDirectory.relativize(path).toString())
                    .map(path -> path.substring(0, path.length() - ".class".length()).replace('\\', '.').replace('/', '.'))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    private static void deleteRecursively(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }
}
