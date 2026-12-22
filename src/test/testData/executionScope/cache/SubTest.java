package ev.legacy;

import com.tngtech.archunit.junit.AnalyzeClasses;
import ev.tests.BaseRules;

@AnalyzeClasses(packages = "ev.target.a")
public class SubTest extends BaseRules {
}
