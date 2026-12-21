package com.example.app;

import com.example.infra.Infra;
import com.example.infra.InfraBase;

import java.util.function.Supplier;

class CallsStaticMethod {
    void call() {
        Infra.run();
    }
}

class CallsInstanceMethod {
    void call(Infra infra) {
        infra.work();
    }
}

class ReadsField {
    int read() {
        return Infra.value;
    }
}

class WritesField {
    void write(Infra infra) {
        infra.count = 1;
    }
}

class Constructs {
    Object create() {
        return new Infra();
    }
}

class ReferencesMethod {
    Runnable reference() {
        return Infra::run;
    }
}

class ReferencesConstructor {
    Supplier<Infra> reference() {
        return Infra::new;
    }
}

class CallsSuperExplicitly extends InfraBase {
    CallsSuperExplicitly() {
        super();
    }
}

class CallsSuperImplicitly extends InfraBase {
    CallsSuperImplicitly() {
    }
}

// The constructor that javac generates calls the constructor of InfraBase from its implicit super().
class ExtendsClass extends InfraBase {
}

// The constructor that javac generates for the anonymous class calls the constructor of InfraBase.
class CreatesAnonymous {
    Object create() {
        return new InfraBase() {
        };
    }
}
