package com.example.infra;

import java.util.Collections;
import java.util.Iterator;

public class InfraItems implements Iterable<String> {
    @Override
    public Iterator<String> iterator() {
        return Collections.emptyIterator();
    }
}
