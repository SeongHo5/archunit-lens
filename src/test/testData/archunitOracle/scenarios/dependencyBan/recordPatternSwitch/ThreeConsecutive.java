package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// All three consecutive cases are merged.
public class ThreeConsecutive {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) -> 1;
            case Holder(InfraB b) -> 2;
            case Holder(InfraC c) -> 3;
            default -> 0;
        };
    }
}
