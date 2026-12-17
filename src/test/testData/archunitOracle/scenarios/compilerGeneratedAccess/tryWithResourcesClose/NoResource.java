package com.example.access;

// Control: a resource that is not declared in a try-with-resources statement is not closed.
public class NoResource {
    void use() {
        Res resource = new Res();
        resource.hashCode();
    }
}
