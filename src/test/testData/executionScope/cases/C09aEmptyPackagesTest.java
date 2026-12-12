package ev.target.a;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import ev.tests.C09EmptyPackagesRules;

@AnalyzeClasses
public class C09aEmptyPackagesTest extends C09EmptyPackagesRules.InheritedRules {
    @ArchTest
    static final ArchTests included = ArchTests.in(C09EmptyPackagesRules.IncludedRules.class);
}
