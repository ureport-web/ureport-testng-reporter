package io.ureport.testng;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testng.ITestNGMethod;
import org.testng.ITestResult;
import org.testng.internal.ConstructorOrMethod;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")

/**
 * Unit tests for UReportListener helpers that don't require a live TestNG suite.
 * Private methods accessed via reflection; ITestResult/ITestNGMethod mocked with Mockito.
 */
class UReportListenerUnitTest {

    private UReportListener listener;
    private Method toIsoMethod;
    private Method resultKeyMethod;
    private Method buildBuildPayloadMethod;
    private Method buildTestPayloadMethod;

    // ── Annotated helper methods for annotation-parsing tests ─────────────────

    @UReport(uid = "TC-001", tags = {"smoke", "auth"}, components = {"Auth"}, teams = {"backend"})
    static void annotatedMethod() {}

    static void unannotatedMethod() {}

    @UReport(uid = "TC-META-001")
    @UReportMeta(key = "jira", values = "AUTH-42")
    static void singleMetaMethod() {}

    @UReport(uid = "TC-META-002")
    @UReportMeta(key = "jira", values = {"AUTH-42", "AUTH-43"})
    static void multiValueMetaMethod() {}

    @UReport(uid = "TC-META-003")
    @UReportMeta(key = "jira", values = "AUTH-42")
    @UReportMeta(key = "jira", values = "AUTH-43")
    static void repeatableMetaMethod() {}

    @UReport(uid = "TC-META-004")
    @UReportMeta(key = "jira", values = "AUTH-42")
    @UReportMeta(key = "sprint", values = "Q3-2026")
    static void multiKeyMetaMethod() {}

    @UReport(uid = "TC-META-005")
    @UReportMeta(key = "tags", values = "should-be-ignored")
    static void reservedKeyMetaMethod() {}

    // ── Setup / teardown ──────────────────────────────────────────────────────

    @BeforeEach
    void setUp() throws Exception {
        listener = new UReportListener();

        toIsoMethod = UReportListener.class.getDeclaredMethod("toIso", long.class);
        toIsoMethod.setAccessible(true);

        resultKeyMethod = UReportListener.class.getDeclaredMethod("resultKey", ITestResult.class);
        resultKeyMethod.setAccessible(true);

        buildBuildPayloadMethod = UReportListener.class.getDeclaredMethod(
                "buildBuildPayload", UReportConfig.class, long.class);
        buildBuildPayloadMethod.setAccessible(true);

        buildTestPayloadMethod = UReportListener.class.getDeclaredMethod(
                "buildTestPayload", ITestResult.class, String.class, UReportConfig.class,
                List.class, Set.class, Map.class);
        buildTestPayloadMethod.setAccessible(true);

        setAllRequired();
    }

    @AfterEach
    void clearProps() {
        System.clearProperty("ureport.serverUrl");
        System.clearProperty("ureport.apiToken");
        System.clearProperty("ureport.product");
        System.clearProperty("ureport.type");
        System.clearProperty("ureport.buildNumber");
        System.clearProperty("ureport.team");
        System.clearProperty("ureport.browser");
        System.clearProperty("ureport.platform");
        System.clearProperty("ureport.stage");
        System.clearProperty("ureport.version");
    }

    // ── toIso ─────────────────────────────────────────────────────────────────

    @Test
    void toIso_formatsEpochZeroAsUtcIso() throws Exception {
        String result = (String) toIsoMethod.invoke(listener, 0L);
        assertEquals("1970-01-01T00:00:00.000Z", result);
    }

    @Test
    void toIso_formatsKnownTimestamp() throws Exception {
        // 2024-01-15T11:30:45.123Z = 1705318245123 ms
        long millis = 1705318245123L;
        String result = (String) toIsoMethod.invoke(listener, millis);
        assertEquals("2024-01-15T11:30:45.123Z", result);
    }

    @Test
    void toIso_alwaysEndsWithZ() throws Exception {
        String result = (String) toIsoMethod.invoke(listener, System.currentTimeMillis());
        assertTrue(result.endsWith("Z"), "ISO string must end with Z: " + result);
    }

    // ── resultKey ─────────────────────────────────────────────────────────────

    @Test
    void resultKey_returnsClassHashMethod() throws Exception {
        ITestResult result = mockResult("com.example.MyTest", "myMethod",
                ITestResult.SUCCESS, null);
        String key = (String) resultKeyMethod.invoke(listener, result);
        assertEquals("com.example.MyTest#myMethod", key);
    }

    // ── Status mapping ────────────────────────────────────────────────────────

    @Test
    void statusMapping_success_notRetried_isPass() throws Exception {
        UReportConfig config = new UReportConfig();
        ITestResult result = mockResult("com.example.T", "t1", ITestResult.SUCCESS, null);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "build1", config, List.of(), Set.of(), Map.of());
        assertEquals("PASS", payload.get("status"));
        assertEquals(false, payload.get("is_rerun"));
    }

    @Test
    void statusMapping_success_inRetriedKeys_isRerunPass() throws Exception {
        UReportConfig config = new UReportConfig();
        ITestResult result = mockResult("com.example.T", "t1", ITestResult.SUCCESS, null);
        Set<String> retried = new HashSet<>(Set.of("com.example.T#t1"));
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "build1", config, List.of(), retried, Map.of());
        assertEquals("RERUN_PASS", payload.get("status"));
        assertEquals(true, payload.get("is_rerun"));
    }

    @Test
    void retry_firstAttemptIsNotRerun_laterAttemptsAre() throws Exception {
        UReportConfig config = new UReportConfig();
        Set<String> retried = new HashSet<>(Set.of("com.example.T#flaky"));
        // attempt 0 failed (TestNG reports a retried failure as SKIP with a throwable), attempt 1 passed
        ITestResult first = mockResult("com.example.T", "flaky", ITestResult.FAILURE, new AssertionError("boom"));
        ITestResult second = mockResult("com.example.T", "flaky", ITestResult.SUCCESS, null);
        when(first.getStartMillis()).thenReturn(1_000L);
        when(first.getEndMillis()).thenReturn(1_100L);
        when(second.getStartMillis()).thenReturn(2_000L);
        when(second.getEndMillis()).thenReturn(2_100L);
        markFirstAttempts(List.of(second, first));

        Map<String, Object> p1 = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, first, "build1", config, List.of(), retried, Map.of());
        Map<String, Object> p2 = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, second, "build1", config, List.of(), retried, Map.of());
        assertEquals("FAIL", p1.get("status"));
        assertEquals(false, p1.get("is_rerun"));
        assertEquals("RERUN_PASS", p2.get("status"));
        assertEquals(true, p2.get("is_rerun"));
    }

    @Test
    void retry_firstAttemptIsFoundByFinishOrder_whenStartTimesAreEqual() throws Exception {
        UReportConfig config = new UReportConfig();
        Set<String> retried = new HashSet<>(Set.of("com.example.T#fast"));
        ITestResult first = mockResult("com.example.T", "fast", ITestResult.FAILURE, new AssertionError("boom"));
        ITestResult second = mockResult("com.example.T", "fast", ITestResult.SUCCESS, null);
        // a fast test and its retry can start and end in the same millisecond
        for (ITestResult r : List.of(first, second)) {
            when(r.getStartMillis()).thenReturn(5_000L);
            when(r.getEndMillis()).thenReturn(5_001L);
        }
        listener.onTestFailure(first);
        listener.onTestSuccess(second);
        // the passed result is listed first, as TestNG's passed set comes before the failed set
        markFirstAttempts(List.of(second, first));

        Map<String, Object> p1 = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, first, "build1", config, List.of(), retried, Map.of());
        Map<String, Object> p2 = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, second, "build1", config, List.of(), retried, Map.of());
        assertEquals(false, p1.get("is_rerun"));
        assertEquals("RERUN_PASS", p2.get("status"));
        assertEquals(true, p2.get("is_rerun"));
    }

    @Test
    void retry_failedRetryIsRerunFail_whenEveryAttemptFails() throws Exception {
        UReportConfig config = new UReportConfig();
        Set<String> retried = new HashSet<>(Set.of("com.example.T#bad"));
        ITestResult first = mockResult("com.example.T", "bad", ITestResult.FAILURE, new AssertionError("boom"));
        ITestResult second = mockResult("com.example.T", "bad", ITestResult.FAILURE, new AssertionError("boom"));
        when(first.getStartMillis()).thenReturn(1_000L);
        when(second.getStartMillis()).thenReturn(2_000L);
        markFirstAttempts(List.of(first, second));

        Map<String, Object> p1 = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, first, "build1", config, List.of(), retried, Map.of());
        Map<String, Object> p2 = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, second, "build1", config, List.of(), retried, Map.of());
        assertEquals(false, p1.get("is_rerun"));
        assertEquals("FAIL", p2.get("status"));
        assertEquals(true, p2.get("is_rerun"));
    }

    @Test
    void dataProviderInvocationsAreEachTheirOwnFirstAttempt() throws Exception {
        UReportConfig config = new UReportConfig();
        // one invocation failed and another passed, but nothing was retried: no rerun at all
        Set<String> retried = new HashSet<>(Set.of("com.example.T#data"));
        ITestResult failing = mockResult("com.example.T", "data", ITestResult.FAILURE, new AssertionError("boom"));
        ITestResult passing = mockResult("com.example.T", "data", ITestResult.SUCCESS, null);
        when(failing.getParameters()).thenReturn(new Object[] {"a"});
        when(passing.getParameters()).thenReturn(new Object[] {"b"});
        when(failing.getStartMillis()).thenReturn(1_000L);
        when(passing.getStartMillis()).thenReturn(2_000L);
        markFirstAttempts(List.of(failing, passing));

        Map<String, Object> pf = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, failing, "build1", config, List.of(), retried, Map.of());
        Map<String, Object> pp = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, passing, "build1", config, List.of(), retried, Map.of());
        assertEquals(false, pf.get("is_rerun"));
        assertEquals("PASS", pp.get("status"));
        assertEquals(false, pp.get("is_rerun"));
    }

    private void markFirstAttempts(List<ITestResult> results) throws Exception {
        Method m = UReportListener.class.getDeclaredMethod("markFirstAttempts", List.class);
        m.setAccessible(true);
        m.invoke(listener, results);
    }

    @Test
    void statusMapping_failure_isFail() throws Exception {
        UReportConfig config = new UReportConfig();
        Throwable t = new AssertionError("expected true but was false");
        ITestResult result = mockResult("com.example.T", "t1", ITestResult.FAILURE, t);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "build1", config, List.of(), Set.of(), Map.of());
        assertEquals("FAIL", payload.get("status"));
    }

    @Test
    void statusMapping_successPercentageFailure_isFail() throws Exception {
        UReportConfig config = new UReportConfig();
        ITestResult result = mockResult("com.example.T", "t1",
                ITestResult.SUCCESS_PERCENTAGE_FAILURE, null);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "build1", config, List.of(), Set.of(), Map.of());
        assertEquals("FAIL", payload.get("status"));
    }

    @Test
    void statusMapping_skip_isSkip() throws Exception {
        UReportConfig config = new UReportConfig();
        ITestResult result = mockResult("com.example.T", "t1", ITestResult.SKIP, null);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "build1", config, List.of(), Set.of(), Map.of());
        assertEquals("SKIP", payload.get("status"));
        assertEquals(false, payload.get("is_rerun"));
    }

    // ── @UReport annotation parsing ───────────────────────────────────────────

    @Test
    void annotation_uidUsedWhenPresent() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("annotatedMethod");
        ITestResult result = mockResultWithMethod("com.example.T", "annotatedMethod",
                ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        assertEquals("TC-001", payload.get("uid"));
    }

    @Test
    void annotation_fallbackUidWhenNoAnnotation() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("unannotatedMethod");
        ITestResult result = mockResultWithMethod("com.example.T", "unannotatedMethod",
                ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        assertEquals("com.example.T#unannotatedMethod", payload.get("uid"));
    }

    @Test
    void annotation_tagsFromAnnotation() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("annotatedMethod");
        ITestResult result = mockResultWithMethod("com.example.T", "annotatedMethod",
                ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        List<String> tags = (List<String>) info.get("tags");
        assertTrue(tags.contains("smoke"));
        assertTrue(tags.contains("auth"));
    }

    @Test
    void annotation_tagsMergedWithTestNgGroups_deduped() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("annotatedMethod");
        // annotatedMethod has tags: smoke, auth
        // groups: smoke, regression  →  merged deduped: smoke, auth, regression
        ITestResult result = mockResultWithMethod("com.example.T", "annotatedMethod",
                ITestResult.SUCCESS, null, m, new String[]{"smoke", "regression"});
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        List<String> tags = (List<String>) info.get("tags");
        assertEquals(3, tags.size(), "Expected 3 deduped tags but got: " + tags);
        assertTrue(tags.contains("smoke"));
        assertTrue(tags.contains("auth"));
        assertTrue(tags.contains("regression"));
    }

    @Test
    void annotation_componentsAndTeams() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("annotatedMethod");
        ITestResult result = mockResultWithMethod("com.example.T", "annotatedMethod",
                ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        assertTrue(((List<?>) info.get("components")).contains("Auth"));
        assertTrue(((List<?>) info.get("teams")).contains("backend"));
    }

    // ── Failure info ──────────────────────────────────────────────────────────

    @Test
    void failureInfo_extractedWhenThrowablePresent() throws Exception {
        UReportConfig config = new UReportConfig();
        Throwable t = new AssertionError("expected 1 but got 2");
        ITestResult result = mockResult("com.example.T", "t1", ITestResult.FAILURE, t);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> failure = (Map<String, Object>) payload.get("failure");
        assertNotNull(failure, "failure block must be present");
        assertEquals("expected 1 but got 2", failure.get("error_message"));
        assertNotNull(failure.get("stack_trace"));
    }

    @Test
    void failureInfo_absentWhenNoThrowable() throws Exception {
        UReportConfig config = new UReportConfig();
        ITestResult result = mockResult("com.example.T", "t1", ITestResult.SUCCESS, null);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        assertFalse(payload.containsKey("failure"), "failure block must be absent on success");
    }

    // ── buildBuildPayload ─────────────────────────────────────────────────────

    @Test
    void buildBuildPayload_requiredFieldsPresent() throws Exception {
        UReportConfig config = new UReportConfig();
        Map<String, Object> payload = (Map<String, Object>) buildBuildPayloadMethod.invoke(
                listener, config, System.currentTimeMillis());
        assertEquals("MyProduct", payload.get("product"));
        assertEquals("E2E", payload.get("type"));
        assertNotNull(payload.get("build"));
        assertNotNull(payload.get("start_time"));
    }

    @Test
    void buildBuildPayload_optionalOmittedWhenNull() throws Exception {
        UReportConfig config = new UReportConfig();
        Map<String, Object> payload = (Map<String, Object>) buildBuildPayloadMethod.invoke(
                listener, config, System.currentTimeMillis());
        assertFalse(payload.containsKey("team"),    "team must be absent when null");
        assertFalse(payload.containsKey("browser"), "browser must be absent when null");
        assertFalse(payload.containsKey("device"),  "device must be absent when null");
    }

    @Test
    void buildBuildPayload_optionalFieldsIncludedWhenSet() throws Exception {
        System.setProperty("ureport.team",    "backend");
        System.setProperty("ureport.browser", "chrome");
        System.setProperty("ureport.stage",   "staging");
        UReportConfig config = new UReportConfig();
        Map<String, Object> payload = (Map<String, Object>) buildBuildPayloadMethod.invoke(
                listener, config, System.currentTimeMillis());
        assertEquals("backend", payload.get("team"));
        assertEquals("chrome",  payload.get("browser"));
        assertEquals("staging", payload.get("stage"));
    }

    // ── Retry detection ───────────────────────────────────────────────────────

    @Test
    void retryDetection_intersectionOfFailedAndPassed() throws Exception {
        // Simulate: t1 failed then passed (retry), t2 passed only
        ITestResult failResult1 = mockResult("com.T", "t1", ITestResult.FAILURE,
                new RuntimeException("fail"));
        ITestResult passResult1 = mockResult("com.T", "t1", ITestResult.SUCCESS, null);
        ITestResult passResult2 = mockResult("com.T", "t2", ITestResult.SUCCESS, null);

        listener.onTestFailure(failResult1);
        listener.onTestSuccess(passResult1);
        listener.onTestSuccess(passResult2);

        // Compute retried keys as generateReport does
        Field failedField = UReportListener.class.getDeclaredField("listenerFailedKeys");
        failedField.setAccessible(true);
        Field passedField = UReportListener.class.getDeclaredField("listenerPassedKeys");
        passedField.setAccessible(true);

        Set<String> failed = (Set<String>) failedField.get(listener);
        Set<String> passed = (Set<String>) passedField.get(listener);
        Set<String> retried = new HashSet<>(failed);
        retried.retainAll(passed);

        assertTrue(retried.contains("com.T#t1"),   "t1 should be retried");
        assertFalse(retried.contains("com.T#t2"),  "t2 was never failed");
    }

    // ── @UReportMeta static annotation ───────────────────────────────────────

    @Test
    void meta_singleValue_storedAsString() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("singleMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "singleMetaMethod", ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        assertEquals("AUTH-42", info.get("jira"), "single value must be stored as plain String");
    }

    @Test
    void meta_multipleValuesInOneAnnotation_storedAsList() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("multiValueMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "multiValueMetaMethod", ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        List<String> jira = (List<String>) info.get("jira");
        assertEquals(List.of("AUTH-42", "AUTH-43"), jira, "multiple values must be stored as List");
    }

    @Test
    void meta_repeatableAnnotationSameKey_accumulated() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("repeatableMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "repeatableMetaMethod", ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        List<String> jira = (List<String>) info.get("jira");
        assertEquals(List.of("AUTH-42", "AUTH-43"), jira, "repeated annotations must accumulate");
    }

    @Test
    void meta_differentKeys_storedSeparately() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("multiKeyMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "multiKeyMetaMethod", ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        assertEquals("AUTH-42", info.get("jira"));
        assertEquals("Q3-2026", info.get("sprint"));
    }

    @Test
    void meta_reservedKeyIgnored() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("reservedKeyMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "reservedKeyMetaMethod", ITestResult.SUCCESS, null, m);
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), Map.of());
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        // tags field must not be overwritten by the @UReportMeta with key="tags"
        assertFalse(info.containsKey("tags") && "should-be-ignored".equals(info.get("tags")),
                "reserved key 'tags' must not be overwritten by @UReportMeta");
    }

    // ── UReportInfo runtime ───────────────────────────────────────────────────

    @Test
    void runtimeInfo_singleValue_storedAsString() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("unannotatedMethod");
        ITestResult result = mockResultWithMethod("com.T", "unannotatedMethod", ITestResult.SUCCESS, null, m);

        Map<String, List<String>> runtimeInfo = Map.of("jira", List.of("AUTH-99"));
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), runtimeInfo);
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        assertEquals("AUTH-99", info.get("jira"));
    }

    @Test
    void runtimeInfo_multipleValues_storedAsList() throws Exception {
        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("unannotatedMethod");
        ITestResult result = mockResultWithMethod("com.T", "unannotatedMethod", ITestResult.SUCCESS, null, m);

        Map<String, List<String>> runtimeInfo = Map.of("jira", List.of("AUTH-10", "AUTH-11"));
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), runtimeInfo);
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        assertEquals(List.of("AUTH-10", "AUTH-11"), info.get("jira"));
    }

    @Test
    void runtimeInfo_mergedWithStaticMeta_accumulated() throws Exception {
        UReportConfig config = new UReportConfig();
        // singleMetaMethod has @UReportMeta(key="jira", values="AUTH-42")
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("singleMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "singleMetaMethod", ITestResult.SUCCESS, null, m);

        Map<String, List<String>> runtimeInfo = Map.of("jira", List.of("AUTH-99"));
        Map<String, Object> payload = (Map<String, Object>) buildTestPayloadMethod.invoke(
                listener, result, "b1", config, List.of(), Set.of(), runtimeInfo);
        Map<String, Object> info = (Map<String, Object>) payload.get("info");
        // AUTH-42 (static) + AUTH-99 (runtime) → list
        List<String> jira = (List<String>) info.get("jira");
        assertTrue(jira.contains("AUTH-42"), "static value must be present");
        assertTrue(jira.contains("AUTH-99"), "runtime value must be present");
        assertEquals(2, jira.size());
    }

    @Test
    void runtimeInfo_capturedViaOnTestSuccess() {
        // Verify UReportInfo.add() values are captured when listener fires onTestSuccess
        UReportInfo.add("sprint", "Q3-2026");
        ITestResult result = mockResult("com.T", "t1", ITestResult.SUCCESS, null);
        listener.onTestSuccess(result);

        // consumeInfo should now be empty (already drained by captureSteps)
        assertTrue(UReportInfo.consumeInfo().isEmpty(), "consumeInfo must be empty after capture");
    }

    @Test
    void runtimeInfo_consumeInfoClearsThreadLocal() {
        UReportInfo.add("key1", "val1");
        UReportInfo.add("key1", "val2");
        Map<String, List<String>> first = UReportInfo.consumeInfo();
        assertEquals(List.of("val1", "val2"), first.get("key1"));

        // Second consume must be empty
        Map<String, List<String>> second = UReportInfo.consumeInfo();
        assertTrue(second.isEmpty(), "ThreadLocal must be cleared after consumeInfo");
    }

    // ── Customs in relation payload ───────────────────────────────────────────

    @Test
    void relation_customsIncludedFromMeta() throws Exception {
        Method buildRelation = UReportListener.class.getDeclaredMethod(
                "buildRelationPayload", String.class, ITestResult.class, UReportConfig.class, Map.class);
        buildRelation.setAccessible(true);

        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("multiKeyMetaMethod");
        ITestResult result = mockResultWithMethod("com.T", "multiKeyMetaMethod", ITestResult.SUCCESS, null, m);

        Map<String, Object> rel = (Map<String, Object>) buildRelation.invoke(
                listener, "TC-META-004", result, config, Map.of());
        Map<String, Object> customs = (Map<String, Object>) rel.get("customs");
        assertNotNull(customs, "customs must be present");
        assertEquals("AUTH-42", customs.get("jira"));
        assertEquals("Q3-2026", customs.get("sprint"));
    }

    @Test
    void relation_customsAbsentWhenNoMeta() throws Exception {
        Method buildRelation = UReportListener.class.getDeclaredMethod(
                "buildRelationPayload", String.class, ITestResult.class, UReportConfig.class, Map.class);
        buildRelation.setAccessible(true);

        UReportConfig config = new UReportConfig();
        Method m = UReportListenerUnitTest.class.getDeclaredMethod("annotatedMethod");
        ITestResult result = mockResultWithMethod("com.T", "annotatedMethod", ITestResult.SUCCESS, null, m);

        Map<String, Object> rel = (Map<String, Object>) buildRelation.invoke(
                listener, "TC-001", result, config, Map.of());
        assertFalse(rel.containsKey("customs"), "customs must be absent when no @UReportMeta");
    }

    // ── Mock helpers ──────────────────────────────────────────────────────────

    private ITestResult mockResult(String className, String methodName, int status, Throwable t) {
        return mockResultWithMethod(className, methodName, status, t, null);
    }

    private ITestResult mockResultWithMethod(
            String className, String methodName, int status, Throwable t, Method method) {
        return mockResultWithMethod(className, methodName, status, t, method, new String[0]);
    }

    private ITestResult mockResultWithMethod(
            String className, String methodName, int status, Throwable t,
            Method reflectMethod, String[] groups) {
        ITestResult result = mock(ITestResult.class);
        ITestNGMethod ngMethod = mock(ITestNGMethod.class);
        org.testng.IClass iClass = mock(org.testng.IClass.class);
        ConstructorOrMethod com = mock(ConstructorOrMethod.class);

        when(result.getStatus()).thenReturn(status);
        when(result.getThrowable()).thenReturn(t);
        when(result.getStartMillis()).thenReturn(System.currentTimeMillis());
        when(result.getEndMillis()).thenReturn(System.currentTimeMillis() + 100);
        when(result.getMethod()).thenReturn(ngMethod);
        when(result.getTestClass()).thenReturn(iClass);

        when(ngMethod.getMethodName()).thenReturn(methodName);
        when(ngMethod.getGroups()).thenReturn(groups != null ? groups : new String[0]);
        when(ngMethod.getConstructorOrMethod()).thenReturn(com);
        when(com.getMethod()).thenReturn(reflectMethod);

        when(iClass.getName()).thenReturn(className);

        return result;
    }

    private void setAllRequired() {
        System.setProperty("ureport.serverUrl", "https://ureport.test");
        System.setProperty("ureport.apiToken",  "tok-123");
        System.setProperty("ureport.product",   "MyProduct");
        System.setProperty("ureport.type",      "E2E");
    }
}
