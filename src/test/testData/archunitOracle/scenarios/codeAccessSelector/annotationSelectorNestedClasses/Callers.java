package com.example.model;

import com.example.acc.Aggregate;
import com.example.acc.Base;
import com.example.acc.Holder;

@Aggregate
class OwnCode {
    int call() {
        return Base.sm();
    }
}

@Aggregate
class LambdaOnly {
    Runnable call() {
        return () -> Base.sm();
    }
}

@Aggregate
class ArgumentOnly {
    Holder call() {
        return new Holder(Base.sm()) {
        };
    }
}

@Aggregate
class AnonymousOnly {
    Runnable call() {
        return new Runnable() {
            @Override
            public void run() {
                Base.sm();
            }
        };
    }
}

@Aggregate
class LocalOnly {
    void call() {
        class Local {
            void go() {
                Base.sm();
            }
        }
        new Local().go();
    }
}

@Aggregate
class NestedOnly {
    static class Nested {
        void go() {
            Base.sm();
        }
    }

    class Inner {
        void go() {
            Base.sm();
        }
    }
}

class Plain {
    int call() {
        return Base.sm();
    }

    @Aggregate
    static class AnnotatedNested {
        void go() {
            Base.sm();
        }
    }
}
