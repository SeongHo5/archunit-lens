package com.example.access;

// SubApi extends Api, yet javac keeps both written bounds: the erasure is Api, which declares call().
public class RedundantCastCall {
    void use(Object value) {
        ((Api & SubApi) value).call();
    }
}
