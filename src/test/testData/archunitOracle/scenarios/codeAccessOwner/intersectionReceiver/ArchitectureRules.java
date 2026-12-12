import com.example.access.Base;
import com.example.access.Port;
import com.example.access.PortBase;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureRules {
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
}
