package org.example;
public class ImplicitParent {}
class ImplicitChild extends ImplicitParent {
    ImplicitChild() { super(); }
    void create() { new ImplicitParent(); }
}
