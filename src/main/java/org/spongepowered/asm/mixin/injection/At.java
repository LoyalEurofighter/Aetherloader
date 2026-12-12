package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
public @interface At {
    enum Shift {
        NONE,
        BEFORE,
        AFTER,
        BY
    }

    String value();
    String target() default "";
    Shift shift() default Shift.NONE;
    int by() default 0;
    int ordinal() default -1;
}
