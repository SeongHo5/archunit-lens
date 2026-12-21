package com.example.app;

import com.example.infra.InfraEmpty;
import com.example.infra.InfraPoint;
import com.example.outer.OuterPair;

class IgnoresEveryComponent {
    boolean check(Object value) {
        return value instanceof InfraPoint(_, _);
    }
}

class IgnoresOneComponent {
    int first(Object value) {
        return value instanceof InfraPoint(int x, _) ? x : 0;
    }
}

class IgnoresComponentsInSwitch {
    int code(Object value) {
        return switch (value) {
            case InfraPoint(_, _) -> 1;
            default -> 0;
        };
    }
}

// The unnamed pattern stands for the whole nested value, so no accessor of a record of infra is called.
class IgnoresNestedRecord {
    boolean check(Object value) {
        return value instanceof OuterPair(_, _);
    }
}

class IgnoresComponentsOfNestedRecord {
    boolean check(Object value) {
        return value instanceof OuterPair(InfraPoint(_, _), _);
    }
}

// Without a component there is no accessor to call, and a type pattern without a name is only a check.
class ChecksTypesOnly {
    boolean check(Object value) {
        return value instanceof InfraEmpty() || value instanceof InfraPoint _;
    }
}
