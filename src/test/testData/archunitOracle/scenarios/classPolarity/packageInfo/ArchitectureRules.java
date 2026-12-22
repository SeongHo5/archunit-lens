import com.example.info.Marked;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Rules of both polarities on the package-info class that javac writes for an annotated package declaration (#159).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_interface = noClasses().that().resideInAPackage("..info.marked..").should().beInterfaces();
    @ArchTest static final ArchRule no_public_type = noClasses().that().resideInAPackage("..info.marked..").should().bePublic();
    @ArchTest static final ArchRule no_enum_or_marked = noClasses()
            .that().resideInAPackage("..info..").should().beEnums().orShould().beAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule no_marked_interface = noClasses()
            .that().resideInAPackage("..info..").should().beInterfaces().andShould().beAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule enums_or_records = classes().that().resideInAPackage("..info..").should().beEnums().orShould().beRecords();
    @ArchTest static final ArchRule enums_or_interfaces = classes().that().resideInAPackage("..info..").should().beEnums().orShould().beInterfaces();
}
