package io.ureport.testng;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Container annotation for repeatable {@link UReportMeta}.
 * Not intended for direct use — Java requires this to support {@code @Repeatable}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface UReportMetas {
    UReportMeta[] value();
}
