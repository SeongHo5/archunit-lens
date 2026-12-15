package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// javac removes the branch of a constant false condition with its try-catch block (#284), so ArchUnit 1.5.0 and later
// read no catch clause here, and ArchUnit Lens reports none.
public class CatchInRemovedBranch {
    private static final boolean ENABLED = false;

    void use() {
        if (ENABLED) {
            try {
                Holder.risky();
            } catch (InfraException e) {
                Holder.recover();
            }
        }
    }
}
