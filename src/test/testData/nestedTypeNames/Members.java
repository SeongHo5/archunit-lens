package com.example.members;

import com.example.shared.Outer;

public class Members {
    @Outer.Nested
    static Outer.Helper helper() {
        return null;
    }

    @Outer.Nested
    String describe() {
        return "";
    }

    void untagged() {
    }

    void call(Outer.Helper helper) {
        Outer.Helper.help(helper);
    }
}
