package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// A record pattern case without a neighbor of the same record type keeps its nested instanceof.
public class SingleCase {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) -> 1;
            default -> 0;
        };
    }
}
