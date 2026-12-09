# ureport-testng-reporter

TestNG reporter that ships test results to [UReport](https://github.com/ureport). Supports Java 11+, Maven, and Gradle.

## Installation

### Maven

```xml
<dependency>
  <groupId>io.github.ureport-web</groupId>
  <artifactId>ureport-testng-reporter</artifactId>
  <version>1.0.0</version>
  <scope>test</scope>
</dependency>
```

### Gradle (Kotlin DSL)

```kotlin
testImplementation("io.github.ureport-web:ureport-testng-reporter:1.0.0")
```

## Configuration

### Register the listener

**testng.xml:**

```xml
<listeners>
  <listener class-name="io.github.ureport-web.testng.UReportListener"/>
</listeners>
```

**Maven Surefire plugin:**

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-surefire-plugin</artifactId>
  <configuration>
    <properties>
      <property>
        <name>listener</name>
        <value>io.github.ureport-web.testng.UReportListener</value>
      </property>
    </properties>
    <systemPropertyVariables>
      <ureport.serverUrl>https://ureport.example.com</ureport.serverUrl>
      <ureport.apiToken>your-api-token</ureport.apiToken>
      <ureport.product>my-app</ureport.product>
      <ureport.type>unit</ureport.type>
    </systemPropertyVariables>
  </configuration>
</plugin>
```

**Gradle (Kotlin DSL):**

```kotlin
test {
  useTestNG { listeners.add("io.github.ureport-web.testng.UReportListener") }
  systemProperty("ureport.serverUrl", "https://ureport.example.com")
  systemProperty("ureport.apiToken", findProperty("ureportToken") ?: "")
  systemProperty("ureport.product", "my-app")
  systemProperty("ureport.type", "unit")
}
```

> [!TIP]
> **The config above is all you need to get started.** `ureport.serverUrl`, `ureport.apiToken`, `ureport.product`, and `ureport.type` are the only required settings. The rest — `ureport.team`, `ureport.browser`, `ureport.stage`, `ureport.version`, and so on — are there when you need them, but there's no need to fill them in just because they exist. Only add a property if it genuinely reflects something meaningful about your build.

### Configuration properties

All properties can be set as system properties (`-Dureport.xxx`) or in `ureport.properties` in the working directory.

| Property | Required | Default | Description |
|---|---|---|---|
| `ureport.serverUrl` | yes | — | UReport server URL |
| `ureport.apiToken` | yes | — | Bearer API token |
| `ureport.product` | yes | — | Product name |
| `ureport.type` | yes | — | Build type (e.g. `unit`, `e2e`) |
| `ureport.buildNumber` | no | timestamp | Build number |
| `ureport.team` | no | — | Team label |
| `ureport.browser` | no | — | Browser label |
| `ureport.device` | no | — | Device label |
| `ureport.platform` | no | — | Platform label |
| `ureport.platform_version` | no | — | Platform version |
| `ureport.stage` | no | — | Stage (e.g. `staging`) |
| `ureport.version` | no | — | App version |
| `ureport.batchSize` | no | `50` | Tests per batch POST |
| `ureport.saveRelations` | no | `true` | Whether to save test relations |
| `ureport.outputFile` | no | — | Path to write JSON output file |
| `ureport.includeSteps` | no | `true` | Whether to include setup/body/teardown steps |
| `ureport.autoDetectPlatform` | no | `true` | Auto-fill `platform`/`platform_version` from OS when not set |
| `ureport.customParams` | no | — | JSON object of custom build parameters sent as `extras` in the build payload. Keys sorted alphabetically. Example: `{"region":"us-east-1","datacenter":"aws"}` |

## Custom Build Parameters

The predefined build fields (`team`, `browser`, `device`, `stage`, `version`) cover common slicing dimensions. `ureport.customParams` lets you attach any number of arbitrary string key-value pairs to a build for dimensions those fields don't cover — cloud region, data centre, shard, cluster, feature flag, etc.

**`ureport.properties`:**

```properties
ureport.customParams={"region":"us-east-1","datacenter":"aws","shard":"3-of-8"}
```

**Maven Surefire system property:**

```xml
<systemPropertyVariables>
  <ureport.customParams>{"region":"us-east-1","datacenter":"aws"}</ureport.customParams>
</systemPropertyVariables>
```

**Gradle:**

```kotlin
systemProperty("ureport.customParams", """{"region":"us-east-1","datacenter":"aws"}""")
```

The value must be a valid JSON object with string values.

Keys are sorted alphabetically before storage so builds with the same parameters group correctly in UReport dashboards. Each key-value pair appears as a labelled tag in the UReport build display (`region=us-east-1`) and can be used as a filter.

Use `ureport.customParams` when the value doesn't map to an existing field. Use the predefined fields (`ureport.team`, `ureport.stage`, etc.) when it does — UReport renders those with dedicated icons and queries them more efficiently.

> **Note:** Predefined fields that are not set are omitted entirely and will not appear in the UReport product lane display or filter sidebar. If none of the predefined fields fit your workflow, you can rely entirely on `ureport.customParams` and the lane/filter UI will show only your custom key-value tags.

## Annotating tests

```java
import io.github.ureport-web.testng.UReport;
import io.github.ureport-web.testng.UReportSteps;

@Test
@UReport(uid = "TC-001", tags = {"smoke"}, components = {"Cart"}, teams = {"checkout"})
public void addToCartTest() throws Exception {
    UReportSteps.step("Open product page", () -> {
        // action
    });
    UReportSteps.step("Click add to cart", () -> {
        // action + assertions
    });
}
```

- `uid` — unique test case ID. Defaults to `ClassName#methodName` when not set.
- `tags` — merged with TestNG groups to form the final tags list.
- `components` / `teams` — labels for filtering in UReport.

## Steps

`UReportSteps.step()` records named steps with pass/fail status. Steps are thread-safe via `ThreadLocal` and safe for parallel test execution.

`@BeforeMethod` / `@AfterMethod` results are automatically captured as `setup` / `teardown` steps.

## Status mapping

| TestNG result | UReport status | `is_rerun` |
|---|---|---|
| PASS (first attempt) | `PASS` | false |
| PASS (a retry after a failed attempt) | `RERUN_PASS` | true |
| FAIL (first attempt) | `FAIL` | false |
| FAIL (a retry) | `FAIL` | true |
| SKIP | `SKIP` | false |

The first attempt of a method (same method and same parameters, earliest start) is never a rerun, even when a later attempt retried it.

## Publishing to Maven Central

Use the `release` profile:

```sh
mvn deploy -Prelease
```

Requires GPG key and Maven Central credentials configured in `~/.m2/settings.xml`.
