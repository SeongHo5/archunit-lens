package com.example.member.implicit;

public class Implicit {
    static {
        System.out.println("first");
    }

    static {
        System.out.println("second");
    }

    {
        System.out.println("instance");
    }

    public Runnable make() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }
}
