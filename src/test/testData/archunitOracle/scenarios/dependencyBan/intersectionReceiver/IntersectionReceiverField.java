package com.example.domain;

import com.example.shared.Factory;

// The static field read through the receiver is owned by SharedPort for the same reason.
public class IntersectionReceiverField {
    int use() {
        return Factory.make().NAMES.size();
    }
}
