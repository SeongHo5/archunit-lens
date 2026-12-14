package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// A type pattern of the same record type is not merged with a record pattern.
public class TypePatternNeighbor {
    int match(Object o) {
        return switch (o) {
            case Holder h when h.hashCode() == 1 -> 1;
            case Holder(InfraB b) -> 2;
            default -> 0;
        };
    }
}
