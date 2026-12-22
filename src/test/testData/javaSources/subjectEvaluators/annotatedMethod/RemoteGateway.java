package com.example;

interface RemoteGateway {
    @com.example.Proxy
    @com.example.Transactional
    @com.example.ComposedTransactional
    @com.example.DeepComposedTransactional
    @com.example.CyclicProxyA
    @com.example.CyclicUnrelatedA
    @com.example.Unrelated
    @com.example.missing.Unresolved
    void execute();
}
