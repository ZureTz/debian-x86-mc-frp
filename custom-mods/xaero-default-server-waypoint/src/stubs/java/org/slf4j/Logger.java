package org.slf4j;

public interface Logger {
    void info(String format, Object... args);
    void warn(String format, Object... args);
}
