package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraConstructed;
import com.example.infrastructure.InfraConstructed.Inner;

// Every second call does not compile: a class without constructors takes no argument, an abstract class has no
// instances, a package-private class is not accessible, and an inner superclass needs an enclosing instance.
class ConstructorCalls {
    void create() {
        new Infra();
        new Infra(1);
        new InfraConstructed.Concrete();
        new InfraConstructed.Abstract();
        new InfraConstructed.Visible();
        new InfraConstructed.Hidden();
    }

    static class NoArguments extends Infra {
        NoArguments() {
            super();
        }
    }

    static class WrongArguments extends Infra {
        WrongArguments() {
            super(1);
        }
    }

    static class WithEnclosingInstance extends Inner {
        WithEnclosingInstance(InfraConstructed outer) {
            outer.super();
        }
    }

    static class WithoutEnclosingInstance extends Inner {
        WithoutEnclosingInstance() {
            super();
        }
    }
}
