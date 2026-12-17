package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// javac merges consecutive cases of the same record type and matches the first component with a nested
// typeSwitch, so no instanceof of InfraA or InfraB is left.
public class TwoConsecutive {
    int match(Object o) {
        return switch (o) {
            case Holder(InfraA a) -> 1;
            case Holder(InfraB b) -> 2;
            default -> 0;
        };
    }
}
