package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// javac compiles the constant to no code, so the try range starts at the call on the next line. ArchUnit Lens does not
// follow the constant and reports nothing.
public class ConstantFirst {
    int use() {
        try {
            final int attempts = 3;
            Holder.risky();
            return attempts;
        } catch (InfraException e) {
            return 0;
        }
    }
}
