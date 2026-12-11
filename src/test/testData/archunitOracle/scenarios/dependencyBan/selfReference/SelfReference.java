package com.example.selfcontained;

public class SelfReference {
    static final SelfReference INSTANCE = new SelfReference();

    SelfReference other() {
        return INSTANCE;
    }
}
