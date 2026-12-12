package com.example.access;

public class Factory {
    public static <T extends Base & Port> T make() {
        return null;
    }

    public static <T extends PortBase & Other> T makePortBase() {
        return null;
    }

    public static <T extends Port & SubApi> T makeInterfaces() {
        return null;
    }

    public static <T> T id(T value) {
        return value;
    }
}
