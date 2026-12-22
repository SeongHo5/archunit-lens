package com.example.domain;

import com.example.infra.Infra;
import com.example.infra.InfraMark;
import com.example.infra.InfraNote;
import java.util.List;

interface Contract {
}

@interface DomainMark {
}

// ArchUnit reads no dependency from an import, a local variable type, a cast, an array creation, or a SOURCE annotation.
@InfraNote
class OnlyNamesInfra {
    void run(Object value) {
        Infra infra = null;
        Object cast = (Infra) value;
        Object array = new Infra[0];
    }
}

class CallsInfra {
    void run() {
        Infra.run();
    }
}

class ReadsInfra {
    int run() {
        return Infra.value;
    }
}

class ReferencesInfra {
    Runnable run() {
        return Infra::run;
    }
}

class ExtendsInfra extends Infra {
}

// The accesses below go to the domain and the JDK only, so only the dependency rules are violated.
class HoldsInfra {
    Infra infra;
}

class HoldsInfraArray {
    Infra[][] infra;
}

class HoldsInfraArgument {
    List<? extends Infra> infra;
}

@InfraMark
class MarkedByInfra {
}

class ChecksInfra {
    boolean run(Object value) {
        return value instanceof Infra;
    }
}

class LiteralInfra {
    Class<?> run() {
        return Infra.class;
    }
}

interface DeclaresInfra {
    Infra run(int value);
}

// The nested and the anonymous class hold the call, not the class around them.
class Outer {
    static class CallsInside {
        void run() {
            Infra.run();
        }
    }

    Runnable anonymous() {
        return new Runnable() {
            @Override
            public void run() {
                Infra.run();
            }
        };
    }
}

class RemovedInfra {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            Infra.run();
        }
    }
}
