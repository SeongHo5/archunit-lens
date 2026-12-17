package com.example.domain;

import com.example.annotations.FieldAndTypeUse;
import com.example.annotations.TypeUseOnly;

public class Order {
    @TypeUseOnly
    String typeUseOnly;

    @FieldAndTypeUse
    String fieldAndTypeUse;

    @TypeUseOnly
    String typeUseOnlyMethod() {
        return null;
    }
}
