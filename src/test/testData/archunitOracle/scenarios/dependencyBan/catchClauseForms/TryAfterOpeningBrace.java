package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// No code precedes the try block, so javac writes a line number for its first instruction. ArchUnit Lens reads only a
// try that starts its line and reports nothing here.
public class TryAfterOpeningBrace {
    void use() { try { Holder.risky(); }
        catch (InfraException e) {
            Holder.recover();
        }
    }
}
