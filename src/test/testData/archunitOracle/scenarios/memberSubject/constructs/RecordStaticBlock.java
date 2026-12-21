package com.example.construct;

public record RecordStaticBlock(int x) {
    static {
        System.out.println("loaded");
    }
}
