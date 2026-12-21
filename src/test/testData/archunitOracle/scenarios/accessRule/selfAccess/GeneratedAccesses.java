package com.example.app;

import java.util.function.IntSupplier;

// The accesses of a class to itself that javac writes without code in the source.

// The static initializer creates the constants, and values() reads and clones the array of them.
enum ModeService {
    FAST
}

enum EmptyModeService {
}

enum BodyModeService {
    FAST {
    }
}

// The constructor writes the fields, and the accessors read them.
record PointService(int x, int y) {
}

record CompactPointService(int x) {
    CompactPointService {
    }

    public int x() {
        return 0;
    }
}

record ReadPointService(int x) {
    ReadPointService(int x) {
        this.x = x;
    }
}

record EmptyPointService() {
}

class FinalInitializedService {
    final int count = 1;
}

class StaticInitializedService {
    static final Object LOCK = new Object();
}

class StaticVariableService {
    static int count = 1;
}

interface InterfaceInitializedService {
    Object LOCK = new Object();
}

// A static constant is in the constant pool, and a field without an initializer is not written.
class ConstantService {
    static final int MAX = 1;

    static final String NAME = "name";

    static int count;

    int size;
}

interface InterfaceConstantService {
    int MAX = 1;
}

// The bridge method compareTo(Object) calls compareTo(ComparedService).
class ComparedService implements Comparable<ComparedService> {
    @Override
    public int compareTo(ComparedService other) {
        return 0;
    }
}

// javac reads the field $assertionsDisabled.
class AssertingService {
    void check(int value) {
        assert value > 0;
    }
}

class Owner {
    int value;

    // The method reads the field this$0, which the constructor writes.
    class ReadsOwnerService {
        int read() {
            return value;
        }
    }

    // javac 17 writes this$0 although nothing reads it (JDK-8271623).
    class IgnoresOwnerService {
    }

    static class NestedQuietService {
    }
}

class Locals {
    // The class reads the field val$value, which its constructor writes.
    static Object capturing(int value) {
        class CapturingService implements IntSupplier {
            @Override
            public int getAsInt() {
                return value;
            }
        }
        return new CapturingService();
    }

    static Object initialized() {
        class InitializedLocalService {
            int count = 1;
        }
        return new InitializedLocalService();
    }

    static Object quiet() {
        class QuietLocalService {
        }
        return new QuietLocalService();
    }
}

class CapturesInAnonymous {
    static IntSupplier create(int value) {
        return new IntSupplier() {
            @Override
            public int getAsInt() {
                return value;
            }
        };
    }
}

class InitializesInAnonymous {
    static Object create() {
        return new Object() {
            int count = 1;
        };
    }
}

class QuietInAnonymous {
    static Object create() {
        return new Object() {
        };
    }
}
