package com.example.shared;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraItems;

public class Sources {
    public static InfraItems items() {
        return new InfraItems();
    }

    public static Infra[] infras() {
        return new Infra[0];
    }

    public static Iterable<String> names() {
        return new InfraItems();
    }
}
