import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_old_date_and_time = GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED;
}
