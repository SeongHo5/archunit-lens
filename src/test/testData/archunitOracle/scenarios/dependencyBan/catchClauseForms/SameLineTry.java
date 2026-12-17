package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// The try block starts on the line of the call before it, so javac writes no line number for its first instruction and
// ArchUnit imports no try-catch block.
public class SameLineTry {
    void use() {
        Holder.prepare(); try { Holder.risky(); } catch (InfraException e) {
            Holder.recover();
        }
    }
}
