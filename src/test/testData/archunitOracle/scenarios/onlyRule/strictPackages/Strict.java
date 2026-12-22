package com.example.app;

// No superclass and no constructor: nothing outside of the package.
interface Contract {
    int size();

    Contract next(Contract previous);
}

interface HasString {
    String name();
}

// An array of a primitive type resides in java.lang, the primitive type itself is no dependency.
interface HasPrimitiveArray {
    int[] values();
}

interface HasOwnArray {
    Contract[] all();
}

class Implicit {
}

class ImplicitWithConstructor {
    ImplicitWithConstructor() {
    }
}

class ExtendsImplicit extends Implicit {
}

class ExplicitObject {
    Object value;
}

enum Mode {
    PLAIN
}

record Point(int x) {
}

@interface Mark {
}

interface ReadsPoint {
    static int read(Point point) {
        return point.x();
    }
}

interface CallsJdk {
    static int read(Contract contract) {
        return contract.next(null).hashCode() + Math.abs(contract.size());
    }
}

// The source accesses no class of the JDK, but javac calls Integer.valueOf(int).
interface Boxes {
    static void box(Contract contract) {
        boxed(contract.size());
    }

    static <T> void boxed(T value) {
    }
}
