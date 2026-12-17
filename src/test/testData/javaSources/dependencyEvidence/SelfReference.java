package com.example.selfcontained;

class SelfReference {
    SelfReference next;
    Neighbor neighbor;
    SelfReference[] others;

    static SelfReference create() {
        return new SelfReference();
    }

    Class<?> type() {
        return SelfReference.class;
    }

    static class Nested {
        Object call() {
            return create();
        }
    }

    // javac evaluates the arguments of the anonymous class creation in SelfReference, and the body in the anonymous class.
    Object worker() {
        return new Thread(String.valueOf(create())) {
            @Override
            public void run() {
                SelfReference.create();
            }
        };
    }
}

class Neighbor {
}
