package com.example.app;

import com.example.infra.InfraItems;
import com.example.infra.InfraMode;
import com.example.infra.InfraResource;

class ClosesResource {
    void use(InfraResource resource) {
        try (InfraResource used = resource) {
        }
    }
}

class IteratesItems {
    int count(InfraItems items) {
        int count = 0;
        for (String item : items) {
            count++;
        }
        return count;
    }
}

class SwitchesMode {
    int code(InfraMode mode) {
        switch (mode) {
            case FAST:
                return 1;
            default:
                return 0;
        }
    }
}

class ReadsConstant {
    Object constant() {
        return InfraMode.FAST;
    }
}

// The types are only named.
class NamesOnly {
    InfraResource resource;

    InfraItems items;

    InfraMode mode;
}
