package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ModifyVariable {
    String[] method() default {};
    At at();
    boolean remap() default true;
    boolean argsOnly() default false;
    int ordinal() default -1;
    int index() default -1;
    int require() default -1;
    int expect() default 1;
    int allow() default -1;
}
