package com.example.model;

public class Registry {
    private Registry() {
    }

    private static class Hidden {
    }

    static class Shared {
    }

    class Inner {
    }

    private class HiddenInner {
    }
}
