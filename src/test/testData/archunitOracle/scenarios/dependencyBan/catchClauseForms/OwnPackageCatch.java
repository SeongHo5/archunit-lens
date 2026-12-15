package com.example.domain;

import com.example.shared.Holder;

public class OwnPackageCatch {
    void use() {
        try {
            Holder.risky();
        } catch (DomainException e) {
            Holder.recover();
        }
    }
}
