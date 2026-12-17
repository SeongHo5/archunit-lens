package io.github.archunitlens.oracle;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PackagePatternCasesTest {
    @Test
    public void generatesTheSameCasesOnEveryRun() {
        List<PackagePatternCases.Case> first = PackagePatternCases.generate();
        List<PackagePatternCases.Case> second = PackagePatternCases.generate();

        assertEquals(PackagePatternCases.PATTERN_COUNT, first.size());
        assertEquals(render(first), render(second));
    }

    @Test
    public void generatesSmallCasesFirst() {
        List<PackagePatternCases.Case> cases = PackagePatternCases.generate();
        int tenth = cases.size() / 10;

        double firstTenth = cases.subList(0, tenth).stream().mapToInt(c -> c.pattern().length()).average().orElse(0);
        double lastTenth = cases.subList(cases.size() - tenth, cases.size()).stream().mapToInt(c -> c.pattern().length()).average().orElse(0);

        assertTrue(firstTenth + " < " + lastTenth, firstTenth < lastTenth);
    }

    @Test
    public void casesFitOneVerdictLine() {
        for (PackagePatternCases.Case generated : PackagePatternCases.generate()) {
            assertFalse(generated.packageNames().isEmpty());
            for (String value : concat(generated)) {
                assertFalse(value, value.contains("\t") || value.contains("\n") || value.contains("\r") || value.contains("\""));
            }
            for (String packageName : generated.packageNames()) {
                assertFalse(packageName, packageName.startsWith(".") || packageName.endsWith(".") || packageName.contains(".."));
            }
        }
    }

    private static List<String> concat(PackagePatternCases.Case generated) {
        List<String> values = new ArrayList<>(generated.packageNames());
        values.add(generated.pattern());
        return values;
    }

    private static String render(List<PackagePatternCases.Case> cases) {
        return cases.stream()
                .map(c -> c.pattern() + " " + c.packageNames())
                .collect(Collectors.joining("\n"));
    }
}
