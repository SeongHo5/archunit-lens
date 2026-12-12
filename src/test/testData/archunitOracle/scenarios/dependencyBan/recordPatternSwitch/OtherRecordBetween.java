package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// Another record type between two cases of the same record type prevents the merge.
public class OtherRecordBetween {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) -> 1;
            case Pair(InfraB b, Object x) -> 2;
            case Holder(InfraC c) -> 3;
            default -> 0;
        };
    }
}
