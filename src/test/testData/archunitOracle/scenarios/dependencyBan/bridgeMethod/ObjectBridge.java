package com.example.domain;

import com.example.shared.Plain;
import com.example.shared.SharedThing;

// Control: the bridge method accept(Object) takes java.lang.Object, so the class does not depend on the
// infrastructure package.
public class ObjectBridge implements Plain<SharedThing> {
    @Override
    public void accept(SharedThing thing) {
    }
}
