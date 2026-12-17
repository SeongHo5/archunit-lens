package com.example.domain;

import com.example.shared.Factory;
import com.example.shared.SharedThing;

// A covariant return type: the bridge method returns InfraThing, the return type of Factory.make().
public class CovariantReturn extends Factory {
    @Override
    public SharedThing make() {
        return null;
    }
}
