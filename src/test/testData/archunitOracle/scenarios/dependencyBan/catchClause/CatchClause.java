package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// ArchUnit 1.4.1 records no dependency for a catch type. ArchUnit 1.5.0 and later report a dependency on
// InfraException here, and so does ArchUnit Lens when the project's ArchUnit is one of them (#142); see
// archunit-version-dependent.txt.
public class CatchClause {
    void use() {
        try {
            Holder.risky();
        } catch (InfraException e) {
            throw new IllegalStateException(e);
        }
    }
}
