package com.example.domain;

import com.example.shared.Box;
import com.example.shared.SharedPort;

// A field read through the same receiver records SharedBase too.
public class CapturedClassBoundField {
    int use(Box<? extends SharedPort> box) {
        return box.get().count;
    }
}
