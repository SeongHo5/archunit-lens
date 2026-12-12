package com.example.shared;

import java.util.ArrayList;
import java.util.List;

public interface SharedPort {
    List<String> NAMES = new ArrayList<>();

    void ping();
}
