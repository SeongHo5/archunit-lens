import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String[] RECORD_PACKAGES = {"..util.."};
    private static final String[] META_PACKAGES = {"..util.."};
    @ArchTest static final ArchRule record_types = classes().that()
            .resideInAnyPackage(RECORD_PACKAGES)
            .and().areMetaAnnotatedWith("com.example.Transactional")
            .should().beRecords().andShould().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule meta_records_are_not_final = classes().that()
            .resideInAnyPackage(META_PACKAGES)
            .and().areMetaAnnotatedWith(com.example.Transactional.class)
            .should().notHaveModifier(JavaModifier.FINAL);
}
