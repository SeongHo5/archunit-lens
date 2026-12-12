package com.example.domain;

import com.example.infrastructure.InfraKind;
import com.example.shared.Kinded;

public class EnumMemberValue {
    void run(@Kinded(InfraKind.FIRST) int count) {
    }
}
