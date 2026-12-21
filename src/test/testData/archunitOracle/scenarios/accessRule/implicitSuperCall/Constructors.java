package com.example.app;

class Plain {
}

class WritesConstructor {
    WritesConstructor() {
    }
}

class CallsObjectConstructor {
    CallsObjectConstructor() {
        super();
    }
}

class ExampleBase {
}

class VarargsBase {
    VarargsBase(int... values) {
    }
}

class Extends extends ExampleBase {
}

class ExtendsWithConstructor extends ExampleBase {
    ExtendsWithConstructor() {
    }

    ExtendsWithConstructor(int value) {
        this();
    }
}

class ExtendsVarargs extends VarargsBase {
}

// The type parameter is no class of its own.
class ExtendsWithParameter<T extends Number> extends ExampleBase {
}

interface Contract {
}

@interface Mark {
}

enum ModeBase {
    FAST,
    SLOW {
    }
}

enum WrittenMode {
    FAST(1);

    WrittenMode(int code) {
    }
}

record Point(int x) {
}

record CompactPoint(int x) {
    CompactPoint {
    }

    CompactPoint() {
        this(0);
    }
}

class CreatesAnonymous {
    CreatesAnonymous() {
        this(0);
    }

    CreatesAnonymous(int value) {
        super();
    }

    static Object contract() {
        return new Contract() {
        };
    }

    static Object base() {
        return new ExampleBase() {
        };
    }

    static Object varargs() {
        return new VarargsBase(1, 2) {
        };
    }
}

class DeclaresLocal extends ExampleBase {
    static Object local() {
        class Local extends ExampleBase {
        }
        return new Local();
    }

    class Inner extends ExampleBase {
    }
}
