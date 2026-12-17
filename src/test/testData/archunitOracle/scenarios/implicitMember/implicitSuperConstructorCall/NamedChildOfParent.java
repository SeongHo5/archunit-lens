package com.example.access;

// Control: the explicit super(String) calls Parent(String) only.
public class NamedChildOfParent extends Parent {
    public NamedChildOfParent() {
        super("named");
    }
}
