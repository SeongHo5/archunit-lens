package com.example.infrastructure;

import java.util.Iterator;
import java.util.List;

public class InfraItems implements Iterable<String> {
    @Override
    public Iterator<String> iterator() {
        return List.of("a").iterator();
    }
}
