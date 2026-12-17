package com.example.model;

// Operation calls Enum.<init>(String, int). The class of the constant body, Operation$1, calls the constructor of
// Operation instead.
public enum Operation {
    PLUS {
        @Override
        int apply(int left, int right) {
            return left + right;
        }
    };

    abstract int apply(int left, int right);
}
