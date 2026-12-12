package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// javac 21 merges a case with a following case that matches every value; javac 25 keeps the instanceof.
public class UnconditionalNeighbor {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) -> 1;
            case Holder(Object x) -> 2;
            default -> 0;
        };
    }
}
