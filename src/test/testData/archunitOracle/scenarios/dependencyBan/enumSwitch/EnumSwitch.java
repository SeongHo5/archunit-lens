package com.example.domain;

import com.example.shared.Kinds;

public class EnumSwitch {
    int rank() {
        switch (Kinds.kind()) {
            case FIRST:
                return 1;
            default:
                return 0;
        }
    }
}
