package com.example.mem;

class Shapes {
    interface Api {
    }

    @interface Tag {
    }

    private record Hidden(int h) {
    }

    record Shared(int s) {
        @Override
        public boolean equals(Object other) {
            return false;
        }
    }

    enum Level {
        LOW;

        Level() {
        }
    }

    void build() {
        record LocalPoint(int p) {
        }
        enum LocalKind {
            ONE
        }
    }
}
