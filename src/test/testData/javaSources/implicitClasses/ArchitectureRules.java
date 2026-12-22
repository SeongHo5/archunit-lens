package com.example;

import com.example.annotations.Internal;
import com.example.annotations.Primary;
import com.example.annotations.Secondary;
import com.example.converted.BaseMapper;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "")
class ArchitectureRules {
    @ArchTest static final ArchRule converted_end_with_Mapper = classes()
            .that().resideInAPackage("..converted..")
            .should().haveSimpleNameEndingWith("Mapper");
    @ArchTest static final ArchRule primary_is_not_secondary = classes()
            .that().areAnnotatedWith(Primary.class)
            .should().notBeAnnotatedWith(Secondary.class);
    @ArchTest static final ArchRule mappers_are_base_mapper_interfaces = classes()
            .that().haveSimpleNameEndingWith("Mapper")
            .should().beInterfaces().andShould().beAssignableTo(BaseMapper.class);
    @ArchTest static final ArchRule interfaces_are_not_internal = classes()
            .that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
}
