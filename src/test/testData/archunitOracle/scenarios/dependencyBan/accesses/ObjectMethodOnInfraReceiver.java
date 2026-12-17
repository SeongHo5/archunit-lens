package com.example.domain;

import com.example.shared.Holder;

public class ObjectMethodOnInfraReceiver {
    int hash() {
        return Holder.get().hashCode();
    }
}
