package com.example.ctor;

class SuppressedFactory {
    private SuppressedFactory() {
    }

    @SuppressWarnings("ArchUnitLens")
    Runnable make() {
        class Step {
        }
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    Runnable unsuppressed() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }
}
