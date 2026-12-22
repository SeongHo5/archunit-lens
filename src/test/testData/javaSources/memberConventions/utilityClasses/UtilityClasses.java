package com.example.util;

class PrivateUtility {
    private PrivateUtility() {}
    static void good() {}
}

class ExplicitUtility {
    ExplicitUtility() {}
    void bad() {}
}

class ImplicitUtility {
    static void good() {}
}

class Container {
    private Container() {}

    private static class HiddenUtility {
        static void good() {}
    }
}
