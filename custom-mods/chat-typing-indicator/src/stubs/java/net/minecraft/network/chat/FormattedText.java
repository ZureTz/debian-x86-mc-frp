package net.minecraft.network.chat;
import java.util.Optional;
public interface FormattedText {
    @FunctionalInterface
    interface StyledContentConsumer<T> {
        Optional<T> accept(Style style, String content);
    }
    default String getString() { throw new AssertionError("stub"); }
    default <T> void visitWithoutResult(StyledContentConsumer<T> consumer, Style rootStyle) {
        throw new AssertionError("stub");
    }
}
