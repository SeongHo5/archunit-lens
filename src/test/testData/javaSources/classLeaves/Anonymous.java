package com.example.anon;

public class Anonymous {
    Object plain = new Object() {
    };

    Object unresolved = new com.example.missing.Unresolved() {
    };

    Object brokenBase = new com.example.anon.BrokenBase() {
    };

    Object port = new com.example.anon.Port() {
    };
}

class BrokenBase extends com.example.missing.Missing {
}
