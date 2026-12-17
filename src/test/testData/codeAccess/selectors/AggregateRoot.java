package com.example.web;

import com.example.acc.Aggregate;
import com.example.acc.Base;
import com.example.acc.Holder;

@Aggregate
public class AggregateRoot {
    int direct() {
        return Base.sm(); // own-code
    }

    Runnable lambda() {
        return () -> Base.sm(); // lambda
    }

    Holder anonymousArgument() {
        return new Holder(Base.sm()) { // anonymous-argument
        };
    }

    Runnable anonymousBody() {
        return new Runnable() {
            @Override
            public void run() {
                Base.sm(); // anonymous-body
            }
        };
    }

    void local() {
        class Local {
            void go() {
                Base.sm(); // local
            }
        }
        new Local().go();
    }

    static class Nested {
        void go() {
            Base.sm(); // nested
        }
    }

    @Aggregate
    static class AnnotatedNested {
        void go() {
            Base.sm(); // annotated-nested
        }
    }
}
