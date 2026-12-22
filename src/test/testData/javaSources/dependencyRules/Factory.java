package com.example.app;
enum Mode { PLAIN { } }
class Factory {
    Runnable make() {
        class LocalImpl implements Runnable { public void run() { } }
        class Helper { }
        new Helper();
        LocalImpl task = new LocalImpl();
        task.run();
        return new Runnable() { public void run() { } };
    }
}
