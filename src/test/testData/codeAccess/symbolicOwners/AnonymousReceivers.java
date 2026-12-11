package com.example;

import com.example.owners.Base;

class AnonymousReceivers {
    void run(Thread thread, Base base) {
        new Thread() {}.start();
        new Thread() {
            @Override
            public void run() {
                start();
                this.start();
            }
        };
        new Base() {}.im();
        var local = new Base() {};
        local.im();
        class LocalBase extends Base {}
        new LocalBase().im();
        new Base() {}.hashCode();
        thread.start();
        base.im();
    }
}
