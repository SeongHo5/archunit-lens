package com.example.app;

class CallsItselfService {
    void run() {
        helper();
    }

    private void helper() {
    }
}

class ReadsItselfService {
    int count;

    int read() {
        return count;
    }
}

class ConstructsItselfService {
    static ConstructsItselfService create() {
        return new ConstructsItselfService();
    }
}

class DelegatingService {
    DelegatingService() {
        this(1);
    }

    DelegatingService(int value) {
    }
}

class ReferencesItselfService {
    Runnable reference() {
        return ReferencesItselfService::run;
    }

    static void run() {
    }
}

class QuietService {
    int twice(int value) {
        return value * 2;
    }
}

// The constructor that javac generates writes the field.
class InitializedService {
    int count = 1;
}

// A nested class is a class of its own, so its call of OuterService is an access and a dependency.
class OuterService {
    static void helper() {
    }

    static class NestedService {
        void run() {
            OuterService.helper();
        }
    }
}
