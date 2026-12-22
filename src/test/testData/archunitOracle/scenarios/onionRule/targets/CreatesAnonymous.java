package com.example.app;

import com.example.internal.Secret;

class CreatesAnonymous {
    Runnable runnable = new Runnable() {
        @Override
        public void run() {
            new Secret();
        }
    };
}
