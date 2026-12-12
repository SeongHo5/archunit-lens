package com.example.domain;

import com.example.shared.Kinds;

// An enum switch with only a default label still reads ordinal() of the selector through a switch map.
public class DefaultOnlyEnumSwitch {
    int rank() {
        switch (Kinds.kind()) {
            default:
                return 0;
        }
    }
}
