import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME;
import static com.tngtech.archunit.library.GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED;

// The description of each rule is compared with the text that ArchUnit gives it.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ArchitectureRules {
    private static final String REASON = "the " + "platform has a better API";

    @ArchTest
    static final ArchRule with_another_reason = GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED.because(REASON);

    @ArchTest
    static final ArchRule with_another_description = OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED.as("no legacy dates");

    @ArchTest
    static final ArchRule with_another_text = (GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED)
        .because("dropped by the next call")
        .as("no legacy dates")
        .because("java.time replaces them")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule allowing_no_classes = NO_CLASSES_SHOULD_USE_JODATIME.allowEmptyShould(true);

    @ArchTest
    static final ArchRule fields_with_another_reason =
        GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.because("tests need a constructor");
}
