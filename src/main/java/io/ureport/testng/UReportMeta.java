package io.ureport.testng;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Attaches custom key/value metadata to a TestNG test method.
 *
 * <p>Repeatable — multiple annotations with the same key are accumulated into an array.
 * A single value is stored as a plain string; two or more values become a list.
 *
 * <pre>{@code
 * @Test
 * @UReport(uid = "TC-LOGIN-001")
 * @UReportMeta(key = "jira", values = {"AUTH-42", "AUTH-43"})
 * @UReportMeta(key = "sprint", values = "Q3-2026")
 * public void loginTest() { ... }
 * }</pre>
 *
 * <p>Custom fields are stored in {@code test.info} and flow into {@code relation.customs}.
 * For dynamic values set at runtime, use {@link UReportInfo#add(String, String)} instead.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@Repeatable(UReportMetas.class)
public @interface UReportMeta {
    /** Metadata key (must not conflict with reserved keys: tags, components, teams, duration). */
    String key();

    /** One or more string values for this key. */
    String[] values();
}
