package com.example.objects;

import com.example.lib.Base;

public class Objects {
    Objects(int value) { // object-subclass-constructor
    }

    Objects() {
        this(0);
    }

    static class Plain { // object-subclass
    }

    static class NotAnObjectSubclass extends Base { // base-subclass
    }

    interface NoConstructor {
    }
}
