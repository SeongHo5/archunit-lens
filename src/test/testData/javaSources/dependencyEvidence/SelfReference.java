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
}

class Neighbor {
}
