package com.example.domain;

import com.example.shared.Holder;

class Generated {
    int use() {
        try (var resource = Holder.resource()) {
        }
        for (String item : Holder.items()) {
        }
        for (Object element : Holder.objects()) {
        }
        switch (Holder.kind()) {
            case FIRST:
                return 1;
            default:
                return 0;
        }
    }
}
