package com.example.access;

import java.util.ArrayList;
import java.util.List;

public interface Port {
    List<String> NAMES = new ArrayList<>();

    void ping();
}
