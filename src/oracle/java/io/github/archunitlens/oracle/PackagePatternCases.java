package io.github.archunitlens.oracle;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Generates the package identifiers and package names that the ArchUnit oracle passes to {@code PackageMatcher}
 * besides the hand-picked identifiers of {@value ArchUnitOracle#PACKAGE_IDENTIFIERS_FILE}.
 *
 * <p>The cases come from {@link Random} with the fixed {@link #SEED}. The Java SE specification fixes the algorithm
 * of {@code Random}, so every JDK that runs the oracle generates the same cases. Identifiers are built from every
 * form the syntax allows ({@code ..}, {@code *}, {@code (*)}, {@code (**)}, {@code [a|b]}, plain segments), segments
 * with {@code $}, digits, underscores, and non-ASCII letters, and malformed forms. Their size grows with the index,
 * so that the first case a comparison fails for is usually a small one. Half of the package names of an identifier
 * are derived from it, so that matches are frequent; the others are drawn from the segment alphabet.
 *
 * <p>This class does not use ArchUnit, so the {@code oracleTest} source set can test it.
 */
public final class PackagePatternCases {
    /** Seed of the generated cases. Changing it, or the alphabets below, changes every generated case. */
    public static final long SEED = 20261212151L;

    /** Number of generated package identifiers. */
    public static final int PATTERN_COUNT = 1500;

    static final int MAX_PACKAGE_NAMES_PER_PATTERN = 8;
    private static final int MAX_PARTS = 6;

    /**
     * Package segments: Java identifiers with {@code $}, {@code _}, digits, and letters outside ASCII. Characters
     * outside ASCII are escaped here and below, so that the cases do not depend on the source encoding of javac.
     */
    static final List<String> SEGMENTS = List.of(
            "a", "b", "c", "ab", "x1", "_", "$", "a$b", "$x", "\u00E9", "\uD55C\uAE00", "\u00DF", "\u01C5x", "a\u0660", "a_1");

    private static final List<String> WILDCARD_PARTS = List.of(
            "*", "a*", "*b", "(*)", "(**)", "[a|b]", "[a.b|c*]", "(a|b*)", "[ab|\u00E9]", "(*|x1)", "[$|_]");

    private static final List<String> MALFORMED_PARTS = List.of(
            "**", "(..)", "[]", "[a]", "[|]", "()", "(|)", "(", ")", "[", "]", "|", "-", " ", "(a|[b|c])", "[(*)|a]", "*)",
            "(*", "\u00AD", "a|b");

    private PackagePatternCases() {
    }

    /** One generated package identifier with the package names to match it against. */
    public static final class Case {
        private final String pattern;
        private final List<String> packageNames;

        Case(String pattern, List<String> packageNames) {
            this.pattern = pattern;
            this.packageNames = List.copyOf(packageNames);
        }

        public String pattern() {
            return pattern;
        }

        public List<String> packageNames() {
            return packageNames;
        }
    }

    /** Returns the {@link #PATTERN_COUNT} cases of {@link #SEED}, the same on every run and every JDK. */
    public static List<Case> generate() {
        Random random = new Random(SEED);
        List<Case> cases = new ArrayList<>(PATTERN_COUNT);
        for (int index = 0; index < PATTERN_COUNT; index++) {
            int maxParts = 1 + index * MAX_PARTS / PATTERN_COUNT;
            List<String> tokens = patternTokens(random, 1 + random.nextInt(maxParts));
            Set<String> packageNames = new LinkedHashSet<>();
            int packageNameCount = 1 + random.nextInt(MAX_PACKAGE_NAMES_PER_PATTERN);
            for (int name = 0; name < packageNameCount; name++) {
                packageNames.add(random.nextBoolean() ? derivedPackageName(random, tokens) : randomPackageName(random, maxParts));
            }
            cases.add(new Case(String.join("", tokens), new ArrayList<>(packageNames)));
        }
        return cases;
    }

    private static List<String> patternTokens(Random random, int parts) {
        List<String> tokens = new ArrayList<>();
        int leading = random.nextInt(10);
        if (leading < 3) {
            tokens.add("..");
        } else if (leading == 3) {
            tokens.add(".");
        }
        for (int part = 0; part < parts; part++) {
            if (part > 0) {
                tokens.add(separator(random));
            }
            tokens.add(part(random));
        }
        int trailing = random.nextInt(10);
        if (trailing < 3) {
            tokens.add("..");
        } else if (trailing == 3) {
            tokens.add(".");
        }
        return tokens;
    }

    private static String separator(Random random) {
        int choice = random.nextInt(40);
        if (choice < 26) {
            return ".";
        }
        if (choice < 36) {
            return "..";
        }
        if (choice < 38) {
            return "";
        }
        return choice == 38 ? "..." : ".(";
    }

    private static String part(Random random) {
        int choice = random.nextInt(20);
        if (choice < 10) {
            return pick(random, SEGMENTS);
        }
        if (choice < 17) {
            return pick(random, WILDCARD_PARTS);
        }
        return pick(random, MALFORMED_PARTS);
    }

    private static String derivedPackageName(Random random, List<String> tokens) {
        StringBuilder name = new StringBuilder();
        for (String token : tokens) {
            if (token.equals(".")) {
                name.append('.');
            } else if (token.equals("..")) {
                name.append('.');
                int extraSegments = random.nextInt(3);
                for (int segment = 0; segment < extraSegments; segment++) {
                    name.append(pick(random, SEGMENTS)).append('.');
                }
            } else {
                name.append(instantiate(random, token));
            }
        }
        return normalized(name.toString());
    }

    /** Replaces the wildcards of {@code part} with segments and keeps the first alternative of a group. */
    private static String instantiate(Random random, String part) {
        if (SEGMENTS.contains(part)) {
            return part;
        }
        if (part.equals("(**)")) {
            return pick(random, SEGMENTS) + (random.nextBoolean() ? "." + pick(random, SEGMENTS) : "");
        }
        StringBuilder instantiated = new StringBuilder();
        boolean otherAlternative = false;
        for (char character : part.toCharArray()) {
            if (otherAlternative) {
                otherAlternative = character != ']' && character != ')';
            } else if (character == '|') {
                otherAlternative = true;
            } else if (character == '*') {
                instantiated.append(pick(random, SEGMENTS));
            } else if ("()[]".indexOf(character) < 0) {
                instantiated.append(character);
            }
        }
        return instantiated.toString();
    }

    private static String randomPackageName(Random random, int maxSegments) {
        int segments = random.nextInt(maxSegments + 2);
        List<String> parts = new ArrayList<>();
        for (int segment = 0; segment < segments; segment++) {
            parts.add(pick(random, SEGMENTS));
        }
        return String.join(".", parts);
    }

    /** A package name as the class file importer sees it: no empty segment. */
    private static String normalized(String name) {
        String collapsed = name.replaceAll("\\.{2,}", ".");
        int start = collapsed.startsWith(".") ? 1 : 0;
        int end = collapsed.endsWith(".") && collapsed.length() > start ? collapsed.length() - 1 : collapsed.length();
        return start >= end ? "" : collapsed.substring(start, end);
    }

    private static String pick(Random random, List<String> values) {
        return values.get(random.nextInt(values.size()));
    }
}
