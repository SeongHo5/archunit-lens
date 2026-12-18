package com.example.priority.api;

import com.example.priority.internal.Store;

// Public, so services_are_public holds; its Store field breaks api_does_not_depend_on_internal.
public class OrderService {
    private Store store;
}
