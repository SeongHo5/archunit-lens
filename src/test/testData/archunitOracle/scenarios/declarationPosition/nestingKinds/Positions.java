package com.example.position;

public class Positions<T> {
    static class StaticNested {
    }

    private class Inner {
        class InnerOfInner {
        }
    }

    interface Api {
        class InInterface {
        }
    }

    enum Mode {
        PLAIN,
        WITH_BODY {
        }
    }

    record Point(int x) {
        class InnerOfRecord {
        }
    }

    @interface Marker {
    }

    class GenericInner<U> {
        class InnerOfGeneric {
        }
    }

    Runnable instanceTask() {
        return new Runnable() {
            class MemberOfAnonymous {
            }

            @Override
            public void run() {
            }
        };
    }

    static Runnable staticTask() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    void locals() {
        class LocalClass {
            class MemberOfLocal {
            }
        }
        record LocalRecord(int x) {
        }
        enum LocalEnum {
            A
        }
        interface LocalInterface {
        }
    }

    static void staticLocals() {
        class StaticContextLocal {
        }
    }
}

class SecondTopLevel {
}
