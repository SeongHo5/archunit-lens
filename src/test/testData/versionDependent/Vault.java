package com.example.clients;

public class Vault {
    private String secret;

    private void open() {
    }

    class Inner {
        // Below bytecode target 11 javac reads the field in Vault.access$000, which ArchUnit before 1.0.0 takes as an access of Vault.
        Object readField() {
            return secret;
        }

        void callMethod() {
            open();
        }

        Object create() {
            return new Vault();
        }
    }
}
