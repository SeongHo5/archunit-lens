package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// Cases of the same record type that another case separates are not merged.
public class SeparatedByOtherCase {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) -> 1;
            case String s -> 2;
            case Holder(InfraB b) -> 3;
            default -> 0;
        };
    }
}
