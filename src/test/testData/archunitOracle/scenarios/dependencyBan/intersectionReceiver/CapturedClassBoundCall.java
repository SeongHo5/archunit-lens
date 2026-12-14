package com.example.domain;

import com.example.shared.Box;
import com.example.shared.SharedPort;

// javac bounds the captured wildcard by SharedBase & SharedPort, class first. Its erasure SharedBase inherits run()
// from InfraRoot, so javac records SharedBase as the owner.
public class CapturedClassBoundCall {
    void use(Box<? extends SharedPort> box) {
        box.get().run();
    }
}
