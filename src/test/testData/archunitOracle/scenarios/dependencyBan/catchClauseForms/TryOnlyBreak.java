package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// javac leaves the jump of the break out of the protected range, so the range of this try block is empty.
public class TryOnlyBreak {
    void use(int times) {
        for (int attempt = 0; attempt < times; attempt++) {
            try {
                break;
            } catch (InfraException e) {
                Holder.recover();
            }
        }
    }
}
