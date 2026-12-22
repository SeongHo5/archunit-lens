package com.example.service;

import com.example.data.Table;
import com.example.listener.TableListener;
import com.example.util.CodeOnly;
import com.example.util.Declares;
import com.example.util.ExtendsListener;

// An imported class that names classes of packages that are not imported.
public interface Registry {
    Table table();

    void register(TableListener listener);

    void register(ExtendsListener listener);

    void register(CodeOnly codeOnly);

    void register(Declares.FieldType declared);

    void register(Declares.ReturnType declared);

    void register(Declares.ThrowsClause declared);

    void register(Declares.Superclass declared);

    void register(Declares.TypeParameterBound<?> declared);

    void register(Declares.Annotated declared);
}
