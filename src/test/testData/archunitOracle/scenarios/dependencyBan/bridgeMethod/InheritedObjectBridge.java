package com.example.domain;

import com.example.shared.Plain;
import com.example.shared.SharedSinkBase;
import com.example.shared.SharedThing;

// Control: the bridge method accept(Object) for the inherited implementation takes java.lang.Object.
public class InheritedObjectBridge extends SharedSinkBase implements Plain<SharedThing> {
}
