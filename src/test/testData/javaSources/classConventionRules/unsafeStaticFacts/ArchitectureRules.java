import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String[] MUTABLE = {"..util.."};
    private static final String[] PACKAGES = {"..util.."};
    static { MUTABLE[0] = "..changed.."; }
    @ArchTest static final ArchRule mutable_array = classes().that()
            .resideInAnyPackage(MUTABLE).should().beRecords();
    @ArchTest static final ArchRule cross_file_array = classes().that()
            .resideInAnyPackage(com.example.Packages.VALUES).should().beRecords();
    @ArchTest static final ArchRule foreign_modifier = classes()
            .should().haveModifier(com.example.JavaModifier.FINAL);
    @ArchTest static final ArchRule unresolved_meta = classes()
            .should().beMetaAnnotatedWith("com.example.missing.Transactional");
    @ArchTest static final ArchRule helper_array = classes().that()
            .resideInAnyPackage(packages()).should().beRecords();
    @ArchTest static final ArchRule helper_escape = classes().that()
            .resideInAnyPackage(PACKAGES).should().beRecords();
    private static String[] packages() { return new String[] {"..util.."}; }
    private static void resideInAnyPackage(String[] values) {}
    static { resideInAnyPackage(PACKAGES); }
}
