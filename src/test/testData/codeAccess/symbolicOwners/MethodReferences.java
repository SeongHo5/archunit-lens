package com.example;

import com.example.owners.Base;
import com.example.owners.Exposed;
import com.example.owners.Sub;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

class MethodReferences extends Base {
    void run(Sub sub, String[] names, int[] numbers) {
        Runnable staticReference = Sub::sm;
        Consumer<Sub> unboundReference = Sub::im;
        Runnable boundReference = sub::im;
        Function<Sub, Integer> objectReference = Sub::hashCode;
        Runnable superReference = super::im;
        Supplier<Object> arrayClone = names::clone;
        Supplier<Object> primitiveArrayClone = numbers::clone;
        Consumer<String> varargsAdapted = Sub::vm;
        Consumer<String[]> varargsDirect = Sub::vm;
        Consumer<Exposed> hiddenDeclaringClass = Exposed::hm;
        Supplier<Sub> constructorReference = Sub::new;
        IntFunction<String[]> arrayConstructorReference = String[]::new;
        class Local {}
        Supplier<Local> localConstructorReference = Local::new;
        int length = names.length;
        names.clone();
        names.hashCode();
    }
}
