import com.example.access.Api;
import com.example.access.Base;
import com.example.access.Both;
import com.example.access.Port;
import com.example.access.PortBase;
import com.example.access.Root;
import com.example.access.RootBase;
import com.example.access.SubApi;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Port_ping = noClasses().should().callMethod(Port.class, "ping");
    @ArchTest
    static final ArchRule no_Base_ping = noClasses().should().callMethod(Base.class, "ping");
    @ArchTest
    static final ArchRule no_PortBase_ping = noClasses().should().callMethod(PortBase.class, "ping");
    @ArchTest
    static final ArchRule no_Port_NAMES = noClasses().should().accessField(Port.class, "NAMES");
    @ArchTest
    static final ArchRule no_Base_NAMES = noClasses().should().accessField(Base.class, "NAMES");
    @ArchTest
    static final ArchRule no_Root_run = noClasses().should().callMethod(Root.class, "run");
    @ArchTest
    static final ArchRule no_RootBase_run = noClasses().should().callMethod(RootBase.class, "run");
    @ArchTest
    static final ArchRule no_Root_count = noClasses().should().accessField(Root.class, "count");
    @ArchTest
    static final ArchRule no_RootBase_count = noClasses().should().accessField(RootBase.class, "count");
    @ArchTest
    static final ArchRule no_Api_call = noClasses().should().callMethod(Api.class, "call");
    @ArchTest
    static final ArchRule no_SubApi_call = noClasses().should().callMethod(SubApi.class, "call");
    @ArchTest
    static final ArchRule no_SubApi_sub = noClasses().should().callMethod(SubApi.class, "sub");
    @ArchTest
    static final ArchRule no_Both_call = noClasses().should().callMethod(Both.class, "call");
}
