package com.example.app;

import com.example.infra.Infra;

class Holder {
    static Infra[] items;

    static Infra[][] grid;

    static int[] values;
}

class ClonesArray {
    Object copy() {
        return Holder.items.clone();
    }
}

class ClonesMatrix {
    Object copy() {
        return Holder.grid.clone();
    }
}

class ClonesInts {
    Object copy() {
        return Holder.values.clone();
    }
}

// The length of an array is read by an instruction of its own, which is no field access.
class ClonesNothingButReadsLength {
    int size() {
        return Holder.items.length;
    }
}
