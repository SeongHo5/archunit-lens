package com.example.app;

import com.example.infra.OldRepository;

class CreatesAnonymous {
    static Object create() {
        return new Object() {
        };
    }
}

class CreatesLocal {
    static Object create() {
        class Row {
        }
        Row[] rows = {new Row()};
        return rows.clone();
    }
}

class CreatesNested {
    static Object create() {
        return new Object() {
            Object part = new Object() {
            };
        };
    }
}

enum Mode {
    PLAIN {
    }
}

class UsesRepository {
    OldRepository repository;

    static Object create() {
        return new OldRepository() {
        };
    }
}
