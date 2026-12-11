package com.example;

enum Operation {
    PLUS {
        @Override
        void apply() {
            describe();
            this.describe();
        }
    };

    abstract void apply();

    void describe() {}

    static void describePlus() {
        PLUS.describe();
    }
}
