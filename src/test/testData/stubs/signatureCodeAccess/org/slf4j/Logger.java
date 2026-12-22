package org.slf4j;
public interface Logger {
    void error(java.lang.String message, java.lang.Throwable failure);
    void error(java.lang.String message, java.lang.Object argument);
    void error(java.lang.String message, java.lang.Object... arguments);
    void error(java.lang.Throwable failure, java.lang.String message);
    void warn(java.lang.String message, java.lang.Throwable failure);
    void warn(java.lang.String message, java.lang.Object argument);
    void info(java.lang.String message, java.lang.Throwable failure);
    void info(java.lang.String message, java.lang.Object argument);
}
