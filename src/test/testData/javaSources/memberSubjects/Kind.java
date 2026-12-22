package com.example.member.implicit;

public enum Kind {
    A;

    static {
        System.out.println("loaded");
    }
}
