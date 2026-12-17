package com.example.access;

public class ApiCaller {
    void call(Api api) {
        api.defaultMethod();
        Api.staticMethod();
        api.abstractMethod();
    }
}
