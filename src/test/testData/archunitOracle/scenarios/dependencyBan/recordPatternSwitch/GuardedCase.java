package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// A guard does not prevent the merge.
public class GuardedCase {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) when o.hashCode() == 1 -> 1;
            case Holder(InfraB b) -> 2;
            default -> 0;
        };
    }
}
