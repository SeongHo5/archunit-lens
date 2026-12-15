package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// javac leaves the instruction of a return without a value out of the protected range, so the range of this try block is
// empty and javac writes no exception table entry for it.
public class TryBareReturn {
    void use() {
        try {
            return;
        } catch (InfraException e) {
            Holder.recover();
        }
    }
}
