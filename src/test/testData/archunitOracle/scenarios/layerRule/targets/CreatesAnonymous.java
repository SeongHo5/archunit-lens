package com.example.app;

import com.example.internal.Secret;

public interface CreatesAnonymous {
    Runnable FIRST = new Runnable() {
        @Override
        public void run() {
            Secret.reset();
        }
    };
    Runnable SECOND = new Runnable() {
        @Override
        public void run() {
            Secret.reset();
        }
    };
}
