package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

public class CatchWithFinally {
    void use() {
        Holder.prepare();
        try {
            Holder.risky();
        } catch (InfraException e) {
            Holder.recover();
        } finally {
            Holder.cleanup();
        }
    }
}
