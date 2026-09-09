package io.ureport.testng;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread-safe helper for attaching custom key/value metadata to a TestNG test at runtime.
 *
 * <p>Use this when metadata values are not known at compile time. For static metadata,
 * prefer the {@link UReportMeta} annotation instead.
 *
 * <p>Values are accumulated per key. A single value is stored as a plain string in
 * {@code test.info}; two or more values for the same key become a list (auto-detect).
 *
 * <pre>{@code
 * @Test
 * public void loginTest() {
 *     UReportInfo.add("jira", "AUTH-42");
 *     UReportInfo.add("jira", "AUTH-43");
 *     UReportInfo.add("sprint", "Q3-2026");
 *     // ... test logic
 * }
 * }</pre>
 *
 * <p>Values are stored in a {@link ThreadLocal} and consumed by {@link UReportListener}
 * immediately after each test completes, preventing leaks between tests on the same thread.
 */
public class UReportInfo {

    private static final ThreadLocal<Map<String, List<String>>> CURRENT_INFO =
            ThreadLocal.withInitial(LinkedHashMap::new);

    /**
     * Adds a custom value for {@code key} to the current test's metadata.
     * May be called multiple times with the same key to accumulate an array.
     */
    public static void add(String key, String value) {
        CURRENT_INFO.get().computeIfAbsent(key, k -> new ArrayList<>()).add(value);
    }

    /**
     * Drains and returns all custom info recorded on the current thread since the last call.
     * Clears the ThreadLocal to prevent leaks between tests sharing the same thread.
     *
     * <p>Called internally by {@link UReportListener} — not intended for test code.
     */
    public static Map<String, List<String>> consumeInfo() {
        Map<String, List<String>> info = new LinkedHashMap<>(CURRENT_INFO.get());
        CURRENT_INFO.remove();
        return Collections.unmodifiableMap(info);
    }
}
