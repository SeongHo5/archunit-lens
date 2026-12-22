import com.example.annotation.OnComponent;
import com.example.annotation.OnField;
import com.example.annotation.OnMethod;
import com.example.annotation.OnParameter;
import com.example.annotation.OnTypeUse;
import com.example.annotation.Untargeted;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMembers;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// An annotation on a record component, which javac copies to the field, the accessor, and the parameter that its @Target
// allows (JLS 9.7.4), in rules on the members of the component (#159). An explicit accessor takes no annotation from the
// component, and a rule reads only what is written on it. Every member of a record named value belongs to the component.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule fields_on_field = fields().that().haveName("value").should().beAnnotatedWith(OnField.class);
    @ArchTest static final ArchRule fields_not_on_field = fields().that().haveName("value").should().notBeAnnotatedWith(OnField.class);
    @ArchTest static final ArchRule methods_on_field = methods().that().haveName("value").should().beAnnotatedWith(OnField.class);
    @ArchTest static final ArchRule methods_not_on_field = methods().that().haveName("value").should().notBeAnnotatedWith(OnField.class);

    @ArchTest static final ArchRule fields_on_method = fields().that().haveName("value").should().beAnnotatedWith(OnMethod.class);
    @ArchTest static final ArchRule fields_not_on_method = fields().that().haveName("value").should().notBeAnnotatedWith(OnMethod.class);
    @ArchTest static final ArchRule methods_on_method = methods().that().haveName("value").should().beAnnotatedWith(OnMethod.class);
    @ArchTest static final ArchRule methods_not_on_method = methods().that().haveName("value").should().notBeAnnotatedWith(OnMethod.class);

    @ArchTest static final ArchRule fields_on_parameter = fields().that().haveName("value").should().beAnnotatedWith(OnParameter.class);
    @ArchTest static final ArchRule fields_not_on_parameter = fields().that().haveName("value").should().notBeAnnotatedWith(OnParameter.class);
    @ArchTest static final ArchRule methods_on_parameter = methods().that().haveName("value").should().beAnnotatedWith(OnParameter.class);
    @ArchTest static final ArchRule methods_not_on_parameter = methods().that().haveName("value").should().notBeAnnotatedWith(OnParameter.class);

    @ArchTest static final ArchRule fields_on_component = fields().that().haveName("value").should().beAnnotatedWith(OnComponent.class);
    @ArchTest static final ArchRule fields_not_on_component = fields().that().haveName("value").should().notBeAnnotatedWith(OnComponent.class);
    @ArchTest static final ArchRule methods_on_component = methods().that().haveName("value").should().beAnnotatedWith(OnComponent.class);
    @ArchTest static final ArchRule methods_not_on_component = methods().that().haveName("value").should().notBeAnnotatedWith(OnComponent.class);

    @ArchTest static final ArchRule fields_on_type_use = fields().that().haveName("value").should().beAnnotatedWith(OnTypeUse.class);
    @ArchTest static final ArchRule fields_not_on_type_use = fields().that().haveName("value").should().notBeAnnotatedWith(OnTypeUse.class);
    @ArchTest static final ArchRule methods_on_type_use = methods().that().haveName("value").should().beAnnotatedWith(OnTypeUse.class);
    @ArchTest static final ArchRule methods_not_on_type_use = methods().that().haveName("value").should().notBeAnnotatedWith(OnTypeUse.class);

    @ArchTest static final ArchRule fields_untargeted = fields().that().haveName("value").should().beAnnotatedWith(Untargeted.class);
    @ArchTest static final ArchRule fields_not_untargeted = fields().that().haveName("value").should().notBeAnnotatedWith(Untargeted.class);
    @ArchTest static final ArchRule methods_untargeted = methods().that().haveName("value").should().beAnnotatedWith(Untargeted.class);
    @ArchTest static final ArchRule methods_not_untargeted = methods().that().haveName("value").should().notBeAnnotatedWith(Untargeted.class);

    @ArchTest static final ArchRule members_untargeted = members().that().haveName("value").should().beAnnotatedWith(Untargeted.class);
    @ArchTest static final ArchRule no_fields_untargeted = noFields().that().haveName("value").should().beAnnotatedWith(Untargeted.class);
    @ArchTest static final ArchRule no_methods_untargeted = noMethods().that().haveName("value").should().beAnnotatedWith(Untargeted.class);
    @ArchTest static final ArchRule no_members_untargeted = noMembers().that().haveName("value").should().beAnnotatedWith(Untargeted.class);
}
