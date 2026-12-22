package com.example.app;

import java.sql.BatchUpdateException;
import java.sql.SQLClientInfoException;
import java.sql.SQLException;
import java.util.Observable;
import java.util.Observer;
import java.util.zip.ZipException;

interface InstanceofSql {
    static boolean check(SQLException e) {
        return e instanceof BatchUpdateException;
    }
}

interface ClassLiteralSql {
    static void use() {
        Object type = SQLClientInfoException.class;
    }
}

// Control: a class that is not assignable to SQLException.
interface OtherClassLiteralSql {
    static void use() {
        Object type = ZipException.class;
    }
}

interface InstanceofDeprecated {
    static boolean check(Object value) {
        return value instanceof Observable;
    }
}

interface ClassLiteralDeprecated {
    static void use() {
        Object type = Observer.class;
    }
}

// Read as a dependency by ArchUnit 1.5.0 and later only.
interface CatchClause {
    static void use(Runnable action) {
        try {
            action.run();
        } catch (NumberFormatException e) {
            return;
        }
    }
}
