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

    int single(Object value) {
        return switch (value) {
            case Wrapper(Infra single) -> 1;
            default -> 0;
        };
    }
}
