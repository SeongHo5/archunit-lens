package com.example.modifiers;

public class Modifiers {
    public static class PublicStatic {
    }

    protected static class ProtectedStatic {
    }

    private static class PrivateStatic {
    }

    static class PackageStatic {
    }

    public class PublicInner {
    }

    protected class ProtectedInner {
    }

    private class PrivateInner {
    }

    final class FinalInner {
    }

    abstract static class AbstractNested {
    }

    interface NestedInterface {
        class InInterface {
        }

        enum InInterfaceEnum {
            A
        }
    }

    @interface NestedAnnotation {
    }

    enum PlainEnum {
        A
    }

    enum EnumWithBody {
        A {
        }
    }

    enum AbstractEnum {
        A {
            @Override
            void f() {
            }
        };

        abstract void f();
    }

    enum EnumImplementingInterface implements Runnable {
        A {
            @Override
            public void run() {
            }
        }
    }

    enum EnumImplementingInterfaceItself implements Runnable {
        A {
        };

        @Override
        public void run() {
        }
    }

    record NestedRecord(int x) {
    }

    sealed interface Shape permits Circle {
    }

    static final class Circle implements Shape {
    }

    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    void locals() {
        class LocalClass {
        }
        abstract class AbstractLocal {
        }
        final class FinalLocal {
        }
        record LocalRecord(int x) {
        }
        enum LocalEnum {
            A
        }
        interface LocalInterface {
        }
    }
}

abstract class PackagePrivateAbstract {
}

final class PackagePrivateFinal {
}

interface TopInterface {
}

interface InterfaceWithClasses {
    Runnable CONSTANT = new Runnable() {
        @Override
        public void run() {
        }
    };

    default void local() {
        class LocalInInterface {
        }
    }
}

@interface TopAnnotation {
}

enum TopEnum {
    A,
    B {
    }
}

record TopRecord(int x) {
}
