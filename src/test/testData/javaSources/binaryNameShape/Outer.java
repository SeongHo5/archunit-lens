package com.example;
class Outer<T> {
    static class Member {}
    Object field = new Object() { class Part {} };
    void run() { class Local { Object nested = new Object() {}; } }
    Thread thread = new Thread(new Runnable() { public void run() {} }) {};
}
