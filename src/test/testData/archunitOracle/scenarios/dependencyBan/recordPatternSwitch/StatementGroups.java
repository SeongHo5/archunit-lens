package com.example.domain;

import com.example.infrastructure.InfraA;
import com.example.infrastructure.InfraB;
import com.example.infrastructure.InfraC;
import com.example.shared.Holder;
import com.example.shared.Outer;
import com.example.shared.Pair;

// Switch labeled statement groups are merged like rules.
public class StatementGroups {
    int match(Object o) {
        switch (o) {
            case Holder(InfraA a):
                return 1;
            case Holder(InfraB b):
                return 2;
            default:
                return 0;
        }
    }
}
