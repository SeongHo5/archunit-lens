package com.example.app;

class UsesItself {
    private UsesItself next;

    UsesItself last() {
        return next == null ? this : next.last();
    }
}

class NamesItself {
    NamesItself next(NamesItself other) {
        return null;
    }
}

class CreatesLocal {
    void run() {
        class Local {
        }
        new Local();
    }
}

class CreatesAnonymous {
    Runnable run() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }
}

class HoldsLocalArray {
    Object run() {
        record Row(int x) {
        }
        Row[] rows = {};
        return rows.clone();
    }
}

class CreatesInDefaultCode {
    Object run() {
        return new Object();
    }
}
