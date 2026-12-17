package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// The merge repeats for a record pattern nested in the first component.
public class NestedRecord {
    int match(Object o) {
        return switch (o) {
            case Outer(Holder(InfraA a)) -> 1;
            case Outer(Holder(InfraB b)) -> 2;
            default -> 0;
        };
    }
}
