package com.example.app;

import com.example.internal.Secret;

public interface ListsSecrets {
    java.util.List<? extends Secret> secrets();
}
