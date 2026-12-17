package com.example.access;

import static com.example.access.Sub.staticField;
import static com.example.access.Sub.staticMethod;

public class StaticImportViaSubclass {
    void use() {
        staticMethod();
        staticField = 4;
    }
}
