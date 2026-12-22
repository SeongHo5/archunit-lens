package com.example.app;
class Node {
    Node next;
    int depth = 1;
    Node last() { return next == null ? this : next.last(); }
    com.example.infra.Infra infra;
}
