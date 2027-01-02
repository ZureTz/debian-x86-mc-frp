package org.slf4j;

public interface Logger {
    void info(String format, Object... arguments);
    void info(String msg);
    void warn(String format, Object... arguments);
    void error(String format, Object... arguments);
}
