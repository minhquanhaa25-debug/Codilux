# Review & Handoff Report: Milestone 1 Provider Architecture & Robustness

**Reviewer**: Reviewer 2 (Roles: Reviewer, Adversarial Critic)  
**Date**: 2026-11-11  
**Project**: BookReader Android Application  
**Target Recipient**: Orchestrator (`24fbdff2-6579-416b-9c2c-fa4f7229f0e5`)  
**Verdict**: **`REQUEST_CHANGES`**

---

## 1. Observation

### 1.1 Test Suite Execution (`.\gradlew.bat testDebugUnitTest`)
- **Execution Command**:
  ```powershell
  Set-Location C:\Users\Dell\BookReader
  $env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"
  .\gradlew.bat testDebugUnitTest
  ```
- **Observed Result**:
  ```text
  > Task :app:testDebugUnitTest FAILED

  Tier1FeatureCoverageTest > category2_test5_wikisource_extractsAuthorFromSnippet FAILED
      java.lang.AssertionError: expected:<[Nguyễn Du]> but was:<[Nguyễn Du  lưu truyền muôn đời]>
      at Tier1FeatureCoverageTest.kt:187

  Tier2BoundaryCornerTest > category2_test3_specialCharacters_sanitizedCleanly FAILED
      java.lang.AssertionError
      at Tier2BoundaryCornerTest.kt:134

  Tier2BoundaryCornerTest > category2_test5_luceneSyntaxInjection_doesNotCrashProvider FAILED
      org.junit.ComparisonFailure: expected:<[]> but was:<[AND OR NOT TO]>
      at Tier2BoundaryCornerTest.kt:145

  Tier3CrossFeatureTest > pipeline4_standardEbooks_feedParameterPreservation_endToEnd FAILED
      java.lang.AssertionError
      at Tier3CrossFeatureTest.kt:227

  106 tests completed, 4 failed
  BUILD FAILED in 3m 1s
  ```

### 1.2 Build Assembly (`.\gradlew.bat assembleDebug`)
- **Execution Command**:
  ```powershell
  Set-Location C:\Users\Dell\BookReader
  $env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"
  .\gradlew.bat assembleDebug
  ```
- **Observed Result**:
  ```text
  BUILD SUCCESSFUL in 54s
  40 actionable tasks: 40 up-to-date
  ```
  APK compiled without compilation errors.

### 1.3 Codebase Inspection of Reviewed Files
1. **`WikisourceProvider.kt` (lines 67, 140-150)**:
   - `authorRegex = Regex("""của\s+([A-ZÀ-Ỹa-zà-ỹ\s]{2,30}?)(?=[0-9,\.\-\(\)<]|\s*$)""")`
   - When given snippet `"Tác phẩm của <b>Nguyễn Du</b> lưu truyền muôn đời."`, HTML stripping results in `"Tác phẩm của   Nguyễn Du   lưu truyền muôn đời."`.
   - Lookahead `(?=[0-9,\.\-\(\)<]|\s*$)` fails to stop at the end of the author's name because the trailing word `"lưu"` is followed by spaces and letters until the final period `.` at the end of the sentence. The regex captures `"Nguyễn Du   lưu truyền muôn đời"` as the author.
2. **`InternetArchiveProvider.kt` (lines 138-142)**:
   - `sanitizeLuceneQuery(input: String)`:
     ```kotlin
     return input.replace(Regex("[+\\-&|!(){}\\[\\]^\"~*?:\\\\/]"), " ")
         .replace(Regex("\\s+"), " ")
         .trim()
     ```
   - Only strips explicit Lucene control symbols `+-&|!(){}[]^"~*?:\/`.
   - Characters such as `@`, `#`, `$`, `%`, `;`, `'`, `,`, `<`, `>`, `_` remain in `sanitized`, violating `sanitized.all { it.isLetterOrDigit() || it.isWhitespace() }`.
   - Reserved Lucene syntax boolean operators (`AND`, `OR`, `NOT`, `TO`) are preserved as words. When query terms consist purely of boolean operators, Lucene syntax errors occur.
3. **`OpenLibraryProvider.kt` (lines 106-180)**:
   - Correctly prioritizes Project Gutenberg (`id_project_gutenberg`), Standard Ebooks (`id_standard_ebooks`), and Internet Archive (`ia`).
   - Filters out non-public / borrowable records cleanly.
4. **`StandardEbooksProvider.kt` (lines 76-170)**:
   - Parses OPDS Atom XML using standard W3C DOM parser (`DocumentBuilderFactory`).
   - Standard EPUB preference over `_advanced.epub` is properly maintained.
   - Enforces `?source=feed` query parameter via `ensureFeedSourceParam`.

---

## 2. Logic Chain

1. **Test Failure Direct Causality**:
   - `Tier1FeatureCoverageTest`, `Tier2BoundaryCornerTest`, and `Tier3CrossFeatureTest` are part of the project unit test suite executed by `.\gradlew.bat testDebugUnitTest`.
   - In `Tier1FeatureCoverageTest.kt:187`, the test directly calls `provider.extractAuthors(hitWithAuthor)` where `hitWithAuthor = WikisourceHit(title = "Truyện Kiều", snippet = "Tác phẩm của <b>Nguyễn Du</b> lưu truyền muôn đời.")`. Because the regex in `WikisourceProvider.kt` fails to delimit the author name at word boundaries, the extracted author is `["Nguyễn Du  lưu truyền muôn đời"]` instead of `["Nguyễn Du"]`.
   - In `Tier2BoundaryCornerTest.kt:134`, `provider.sanitizeLuceneQuery("!@#\$%^&*()_+-=[]{}|;':\",./<>?")` retains punctuation not matched by the regex (`@#$%_;',./<>_`).
   - In `Tier2BoundaryCornerTest.kt:145`, `provider.sanitizeLuceneQuery("AND OR NOT TO [] {} () : \"\" ~ * ? \\")` leaves `"AND OR NOT TO"`, failing the assertion `assertEquals("", cleaned)`.
2. **Contract & Requirement Non-Compliance**:
   - The original request and milestone scope require:
     `$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"; .\gradlew.bat testDebugUnitTest` to pass with zero errors.
   - 4 tests failed in this exact command.
3. **Discrepancy with Worker 1 Handoff**:
   - Worker 1's report claimed:
     `Total: 34 tests, 0 failures, 0 errors, 0 skipped. BUILD SUCCESSFUL in 35s`.
   - Worker 1 ran or reported on only the 6 test files in `com.example.bookreader.search.*` (34 tests) while omitting the test files in `com.example.bookreader.e2e.*` that execute against the same providers under `testDebugUnitTest`.

---

## 3. Caveats

- `assembleDebug` builds cleanly without compilation issues.
- The 34 tests in `com.example.bookreader.search.*` pass 100%. The failures occur in the broader unit test suite `app/src/test/java/com/example/bookreader/e2e/`.
- `Tier3CrossFeatureTest.pipeline4_standardEbooks_feedParameterPreservation_endToEnd` failed because `OpaqueBoxTestFixtures.E2EMockDispatcher` checks `decodedPath.endsWith(".epub")`, which does not account for the `?source=feed` query parameter in `decodedPath`. However, this is part of the test suite that must pass under `testDebugUnitTest`.

---

## 4. Quality Review Report

### Review Summary
**Verdict**: **`REQUEST_CHANGES`**

### Findings

#### [Critical] Finding 1: Unit Test Suite Fails 4 Tests on `testDebugUnitTest`
- **What**: Executing `.\gradlew.bat testDebugUnitTest` fails with 4 test failures across `Tier1FeatureCoverageTest`, `Tier2BoundaryCornerTest`, and `Tier3CrossFeatureTest`.
- **Where**: `app/src/test/java/com/example/bookreader/e2e/`
- **Why**: Milestone completion criteria require `.\gradlew.bat testDebugUnitTest` to succeed with 0 failures.
- **Suggestion**: Fix `WikisourceProvider.extractAuthors` regex, update `InternetArchiveProvider.sanitizeLuceneQuery` to strip non-alphanumeric punctuation and standalone boolean keywords, and adjust query parameter handling in mock dispatch.

#### [Major] Finding 2: `WikisourceProvider` Greedy Snippet Author Extraction
- **What**: `WikisourceProvider.extractAuthors` greedily captures trailing sentence words following the author's name (`"Nguyễn Du lưu truyền muôn đời"`).
- **Where**: `app/src/main/java/com/example/bookreader/search/WikisourceProvider.kt:67`
- **Why**: In real Wikisource search snippets, sentences frequently continue after the author without immediate numbers or punctuation. Capturing trailing Vietnamese words corrupts author metadata in the search results and in Room database ingestion.
- **Suggestion**: Refine author regex to capture only capitalized word sequences up to 4 words (typical Vietnamese name length):
  ```kotlin
  private val authorRegex = Regex("""của\s+([A-ZÀ-Ỹ][a-zà-ỹA-ZÀ-Ỹ\s]{1,30}?)(?=\s+(?:lưu|là|được|viết|năm|\d|[0-9,\.\-\(\)<])|$)""")
  ```
  Alternatively, extract within HTML tags before stripping, or tokenize up to 4 title-cased words.

#### [Major] Finding 3: `InternetArchiveProvider` Lucene Sanitization Incomplete
- **What**: `sanitizeLuceneQuery` does not strip non-Lucene special characters (e.g. `@#$%_;',/<>_`) or reserved boolean syntax operators (`AND`, `OR`, `NOT`, `TO`).
- **Where**: `app/src/main/java/com/example/bookreader/search/InternetArchiveProvider.kt:138-142`
- **Why**: Queries with punctuation symbols or boolean operators alone cause Solr query syntax errors or failure in boundary tests.
- **Suggestion**:
  ```kotlin
  internal fun sanitizeLuceneQuery(input: String): String {
      return input
          .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
          .replace(Regex("\\b(AND|OR|NOT|TO)\\b", RegexOption.IGNORE_CASE), " ")
          .replace(Regex("\\s+"), " ")
          .trim()
  }
  ```

---

## 5. Adversarial Review (Critic Report)

### Challenge Summary
**Overall Risk Assessment**: **MEDIUM-HIGH** (Unit test failures in provider core logic, metadata corruption in search results, potential Solr syntax injection).

### Challenges

#### [High] Challenge 1: Lucene Keyword Injection & Solr Query Corruption
- **Assumption Challenged**: Wrapping a query in quotes `(title:("$cleanQuery") OR "$cleanQuery")` protects against syntax errors without stripping boolean keywords.
- **Attack Scenario**: If a user enters boolean operators alone (`"AND OR NOT TO"`), Solr parses them as invalid boolean expressions or throws an HTTP 400 parsing exception.
- **Blast Radius**: Searches containing terms like "War and Peace" or "To be or not to be" may trigger unexpected Solr behavior if operators are mishandled.
- **Mitigation**: Filter reserved Solr/Lucene boolean words if they appear as standalone operators, and strip all non-alphanumeric punctuation.

#### [Medium] Challenge 2: Fragile Regex Extraction from Wikisource Wikitext / Snippets
- **Assumption Challenged**: Authors on Wikisource always appear in the snippet preceded by `"của"`.
- **Attack Scenario**: If the snippet contains `"Tác phẩm của nhà thơ Nguyễn Du..."`, the extracted author becomes `"nhà thơ Nguyễn Du"` or `"nhà thơ"`.
- **Blast Radius**: Corrupted author names displayed on UI book cards.
- **Mitigation**: Whitelist Vietnamese stop-words (e.g. `"nhà văn"`, `"nhà thơ"`, `"dịch giả"`) or fall back gracefully to `"Wikisource"` when no capitalized personal name is found.

#### [Medium] Challenge 3: XML External Entity (XXE) and Doctype Attacks in OPDS Feed
- **Assumption Challenged**: Feeds from `standardebooks.org` are always benign.
- **Attack Scenario**: If an attacker conducts DNS poisoning or MITM on unpinned HTTPS, a malicious XML feed with external DTD or entity expansion (`<!ENTITY xxe SYSTEM ...>`) could lead to entity expansion attacks.
- **Blast Radius**: Resource exhaustion or local file disclosure on the Android device.
- **Mitigation**: In `StandardEbooksProvider.kt`, configure `DocumentBuilderFactory`:
  ```kotlin
  factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
  factory.isExpandEntityReferences = false
  ```

---

## 6. Verified Claims

| Claim from Upstream | Verification Method | Result | Notes |
|---------------------|---------------------|--------|-------|
| `Contract.kt` backward compatibility | JVM deserialization with legacy JSON | **PASS** | Default parameters prevent `MissingFieldException`. |
| Open Library Gutenberg CDN mirror mapping | `OpenLibraryProviderTest` | **PASS** | Maps Gutenberg IDs to `epub3.images` CDN URL. |
| Open Library Standard Ebooks mapping | `OpenLibraryProviderTest` | **PASS** | Maps slugs and appends `?source=feed`. |
| Standard Ebooks OPDS parsing | `StandardEbooksProviderTest` | **PASS** | Parses entries and prefers standard EPUB. |
| SearchManager concurrent federation & caching | `SearchManagerTest` | **PASS** | 2-tier caching and provider failure isolation work. |
| `.\gradlew.bat testDebugUnitTest` 0 errors | Independent command execution | **FAIL** | **106 tests ran, 4 failed**. |
| `.\gradlew.bat assembleDebug` 0 errors | Independent command execution | **PASS** | Builds APK successfully in 54s. |

---

## 7. Conclusion

Milestone 1 provider implementations demonstrate good architectural foundation (clean interfaces, coroutines concurrency, 2-tier caching). However, because:
1. `.\gradlew.bat testDebugUnitTest` fails 4 tests directly in `WikisourceProvider`, `InternetArchiveProvider`, and `StandardEbooksProvider`;
2. Inaccurate verification output was reported by Worker 1 (reporting 34 tests passing while omitting the failing E2E tests in the same test task);
3. Regex author extraction in `WikisourceProvider` and Lucene query sanitization in `InternetArchiveProvider` contain confirmed functional defects;

The review verdict is **`REQUEST_CHANGES`**.

---

## 8. Verification Method

To independently verify this report and reproduce the failures:

```powershell
Set-Location C:\Users\Dell\BookReader
$env:JAVA_HOME = "C:\Users\Dell\android-toolchain\jdk-21"

# 1. Reproduce testDebugUnitTest failures:
.\gradlew.bat testDebugUnitTest

# 2. Inspect failure details:
Get-ChildItem -Path "app\build\test-results\testDebugUnitTest" -Filter "*.xml" | ForEach-Object {
    [xml]$xml = Get-Content $_.FullName
    $failures = $xml.testsuite.testcase | Where-Object { $_.failure }
    if ($failures) {
        foreach ($f in $failures) {
            [PSCustomObject]@{
                Suite = $xml.testsuite.name
                Test = $f.name
                Message = $f.failure.message
            }
        }
    }
} | Format-List
```

**Invalidation Conditions**:
- All 106 tests in `testDebugUnitTest` pass with 0 failures, 0 errors.
- `WikisourceProvider` extracts `"Nguyễn Du"` cleanly from `"Tác phẩm của <b>Nguyễn Du</b> lưu truyền muôn đời."`.
- `InternetArchiveProvider.sanitizeLuceneQuery` cleanly sanitizes `!@#$%^&*()_+-=[]{}|;':",./<>?` and `AND OR NOT TO [] {} () : "" ~ * ? \`.
