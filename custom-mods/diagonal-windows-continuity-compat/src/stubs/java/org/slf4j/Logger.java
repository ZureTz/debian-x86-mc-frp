package org.slf4j;

public interface Logger {
    void info(String msg);
    void info(String format, Object... arguments);
    void debug(String format, Object... arguments);
    void warn(String format, Object... arguments);
    void error(String msg, Throwable t);
}
