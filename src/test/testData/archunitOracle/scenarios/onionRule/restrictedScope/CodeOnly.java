package com.example.app.tools;

import com.example.app.model.Item;

// ArchUnit reads the declarations of a class that is not imported, not its code.
public interface CodeOnly {
    static boolean isItem(Object item) {
        return item instanceof Item;
    }
}
