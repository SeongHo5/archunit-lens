package com.example;

import static com.example.owners.Sub.SF;
import static com.example.owners.Sub.sm;

class StaticImportCalls {
    void run() {
        sm();
        SF = 3;
        com.example.owners.Sub.sm();
        com.example.owners.Base.sm();
    }
}
