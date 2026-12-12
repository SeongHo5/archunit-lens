package com.example.domain;

import com.example.infrastructure.InfraSupport.Kind;
import com.example.shared.Holder;
import com.example.shared.Holder.KindBox;

class EnumSwitches {
    int defaultOnly() {
        switch (Holder.kind()) {
            default:
                return 0;
        }
    }

    <K extends Kind> int typeVariable(K kind) {
        return switch (kind) {
            default -> 0;
        };
    }

    int captured(KindBox<?> box) {
        return switch (box.get()) {
            default -> 0;
        };
    }
}
