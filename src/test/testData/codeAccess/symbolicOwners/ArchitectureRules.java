package com.example;

import com.example.owners.Base;
import com.example.owners.Holder;
import com.example.owners.Overriding;
import com.example.owners.Plain;
import com.example.owners.Sub;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule object_wait = noClasses().should().callMethod(Object.class, "wait");
    @ArchTest static final ArchRule object_notify = noClasses().should().callMethod(Object.class, "notify");
    @ArchTest static final ArchRule object_hashCode = noClasses().should().callMethod(Object.class, "hashCode");
    @ArchTest static final ArchRule plain_hashCode = noClasses().should().callMethod(Plain.class, "hashCode");
    @ArchTest static final ArchRule overriding_hashCode = noClasses().should().callMethod(Overriding.class, "hashCode");
    @ArchTest static final ArchRule runnable_hashCode = noClasses().should().callMethod(Runnable.class, "hashCode");
    @ArchTest static final ArchRule current_wait = noClasses().should().callMethod(ObjectMethodCalls.class, "wait");
    @ArchTest static final ArchRule defaults_hashCode = noClasses().should().callMethod(ObjectMethodCalls.Defaults.class, "hashCode");
    @ArchTest static final ArchRule current_notify = noClasses().should().callMethod(ObjectMethodCalls.class, "notify");

    @ArchTest static final ArchRule base_sm = noClasses().should().callMethod(Base.class, "sm");
    @ArchTest static final ArchRule sub_sm = noClasses().should().callMethod(Sub.class, "sm");
    @ArchTest static final ArchRule outer_sm = noClasses().should().callMethod(StaticOuter.class, "sm");
    @ArchTest static final ArchRule base_SF = noClasses().should().accessField(Base.class, "SF");
    @ArchTest static final ArchRule sub_SF = noClasses().should().accessField(Sub.class, "SF");
    @ArchTest static final ArchRule outer_SF = noClasses().should().accessField(StaticOuter.class, "SF");
    @ArchTest static final ArchRule base_im = noClasses().should().callMethod(Base.class, "im");
    @ArchTest static final ArchRule outer_im = noClasses().should().callMethod(StaticOuter.class, "im");

    @ArchTest static final ArchRule holder_nested_nm = noClasses().should().callMethod(Holder.Nested.class, "nm");
    @ArchTest static final ArchRule holder_nm = noClasses().should().callMethod(Holder.class, "nm");

    @ArchTest static final ArchRule thread_start = noClasses().should().callMethod(Thread.class, "start");
    @ArchTest static final ArchRule operation_describe = noClasses().should().callMethod(Operation.class, "describe");
}
