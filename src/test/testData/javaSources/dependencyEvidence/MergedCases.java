package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder.Wrapper;

class MergedCases {
    int merged(Object value) {
        return switch (value) {
            case Wrapper(Infra infra) -> 1;
            case Wrapper(String text) -> 2;
            default -> 0;
        };
    }

    // javac 21.0.2 merges these cases and drops the check of Infra; javac 21.0.13 and 25 keep it.
    int unconditionalNeighbor(Object value) {
        return switch (value) {
            case Wrapper(Infra first) -> 1;
            case Wrapper(Object other) -> 2;
            default -> 0;
        };
    }

    int single(Object value) {
        return switch (value) {
            case Wrapper(Infra single) -> 1;
            default -> 0;
        };
    }
}
