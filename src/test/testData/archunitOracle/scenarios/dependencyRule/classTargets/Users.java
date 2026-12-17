package com.example.app;

import com.example.infra.Exact;
import com.example.infra.FooAdapter;
import com.example.infra.LegacyApi;
import com.example.infra.Plain;
import com.example.infra.Port;
import com.example.infra.PortImpl;

class UsesAdapter {
    FooAdapter adapter;
}

// The owner of a call is known by its name only; its class is looked up.
class CallsAdapter {
    void run() {
        FooAdapter.run();
    }
}

// An array type is a dependency on its element class too.
class UsesAdapterArray {
    FooAdapter[] adapters;
}

// The array type itself is not imported as a class: no target leaf but a package leaf selects it.
class UsesPlainArray {
    Plain[] plains;
}

class UsesLegacy {
    LegacyApi legacy;
}

class UsesPortImpl {
    PortImpl implementation;
}

class UsesPort {
    Port port;
}

class UsesExact {
    Exact exact;
}

class UsesPlain {
    Plain plain;
}

class UsesOwnPackage {
    Helper helper;
}

// Port is a supertype of PortImpl, which the rule imports.
interface ReturnsPort {
    Port port();
}

interface ReturnsPortImpl {
    PortImpl implementation();
}

interface ReturnsPlain {
    Plain plain();
}
