package com.example.app;
import com.example.infra.*;
class Generated extends Base { }
class Written extends Base {
    Written() { }
    Written(int value) { this(); }
    Written(long value) { super(); }
}
class Varargs extends VarargsBase { }
class Anonymous extends Base {
    Anonymous() { super(); }
    Object base() { return new Base() { }; }
    Object port() { return new Port() { }; }
}
enum Modes { PLAIN, BODY { } }
interface Untouched { }
