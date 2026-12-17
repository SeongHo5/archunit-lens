package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// After the first components are merged, the merge continues with the second components.
public class SecondComponent {
    int match(Object o) {
        return switch (o) {
            case Pair(String s, InfraA a) -> 1;
            case Pair(String t, InfraB b) -> 2;
            default -> 0;
        };
    }
}
