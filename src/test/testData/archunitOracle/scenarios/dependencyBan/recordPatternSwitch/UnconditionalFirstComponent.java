package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// The first components match every value, so the merge stops there and the second components keep
// their instanceof checks.
public class UnconditionalFirstComponent {
    int match(Object o) {
        return switch (o) {
            case Pair(Object x, InfraA a) -> 1;
            case Pair(Object y, InfraB b) -> 2;
            default -> 0;
        };
    }
}
