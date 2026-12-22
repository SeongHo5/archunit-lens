package com.example.util;

import com.example.data.Stored;
import com.example.data.Table;
import com.example.data.TableException;

public interface Declares {
    interface FieldType {
        Table TABLE = null;

        FarAway farAway();
    }

    interface ReturnType {
        Table table();
    }

    interface ThrowsClause {
        void load() throws TableException;
    }

    class Superclass extends Table {
    }

    interface TypeParameterBound<T extends Table> {
    }

    @Stored
    interface Annotated {
    }
}
