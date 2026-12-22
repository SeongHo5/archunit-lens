package com.example.local;

public class LocalConstructors {
    public LocalConstructors() {
    }

    public static Object explicit() {
        class Explicit {
            private Explicit() {
            }
        }
        return new Explicit();
    }

    public static Object nested() {
        class Outer {
            public Outer() {
            }

            class ExplicitStep {
                private ExplicitStep() {
                }
            }

            private class DefaultStep {
            }

            Object step() {
                return new ExplicitStep();
            }
        }
        return new Outer().new DefaultStep();
    }

    public static Object packagePrivate() {
        class PackagePrivate {
        }
        return new PackagePrivate();
    }

    public static Object constant() {
        enum Level { LOW }
        return Level.LOW;
    }
}
