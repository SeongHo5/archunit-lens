package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// The outer cases are merged, but the nested record types differ, so the nested instanceof checks stay.
public class NestedDifferentRecords {
    int match(Object o) {
        return switch (o) {
            case Outer(Holder(InfraA a)) -> 1;
            case Outer(Pair(InfraB b, Object x)) -> 2;
            default -> 0;
        };
    }
}
