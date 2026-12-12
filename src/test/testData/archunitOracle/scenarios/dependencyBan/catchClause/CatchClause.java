package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// The verdict of this class belongs to the ArchUnit 1.4.1 baseline, which records no dependency for a catch
// type. ArchUnit 1.5.0 and later report a dependency on InfraException here (#142).
public class CatchClause {
    void use() {
        try {
            Holder.risky();
        } catch (InfraException e) {
            throw new IllegalStateException(e);
        }
    }
}
