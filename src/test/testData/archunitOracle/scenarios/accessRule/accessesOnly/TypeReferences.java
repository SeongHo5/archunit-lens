package com.example.app;

import com.example.infra.Infra;
import com.example.infra.InfraContract;
import com.example.infra.InfraException;
import com.example.infra.InfraMark;

class FieldTypeOnly {
    Infra infra;
}

class SignatureOnly {
    Infra convert(Infra input) throws InfraException {
        return input;
    }
}

@InfraMark
class AnnotatedOnly {
}

class TypeChecksOnly {
    boolean check(Object value) {
        return value instanceof Infra;
    }

    Class<?> type() {
        return Infra.class;
    }

    Object cast(Object value) {
        return (Infra) value;
    }
}

class ImplementsOnly implements InfraContract {
}

interface InterfaceExtendsOnly extends InfraContract {
}

// javac inlines the constant, so the class file holds no access to Infra.
class InlinedConstant {
    int max() {
        return Infra.MAX;
    }
}
