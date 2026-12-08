# Dispatch: Spec Miner 3 (M1 Investigation - InternetArchive & Wikisource Providers)

## Objective
Investigate and specify the implementations of `InternetArchiveProvider` and `WikisourceProvider`:
1. Detail `InternetArchiveProvider`:
   - Endpoint: `https://archive.org/advancedsearch.php` with Lucene query for public texts (`format:EPUB OR format:"Text PDF"`).
   - Parameters: `fl[]=identifier,title,creator,language,format,year,downloads`, `sort[]=downloads desc`, `rows=20`, `output=json`.
   - Thumbnail URL generation: `https://archive.org/services/img/{identifier}`.
   - Response parsing using Kotlinx Serialization or `org.json.JSONObject`.
2. Detail `WikisourceProvider`:
   - MediaWiki API: `https://vi.wikisource.org/w/api.php?action=query&list=search&srsearch={query}&format=json`.
   - Parsing search results (`query.search[]` with `title`, `snippet`).
   - Constructing export download URL: `https://ws-export.wmcloud.org/tool/book.php?lang=vi&format=epub&page={title}`.
3. Detail unit testing strategies for both providers (using mock responses or mocked OkHttp Call/Response) to verify search results for "Đắc nhân tâm" and "Truyện Kiều".

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- `C:\Users\Dell\BookReader\PROJECT.md`
- `C:\Users\Dell\BookReader\.agents\teamwork\orch_sub_m1\SCOPE.md`
- `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_3\handoff.md`

## Output Requirements
Write your comprehensive specification report to:
`C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_m1_3\handoff.md`
Include:
- Observation (API schemas, endpoints, response samples)
- Logic Chain
- Exact implementation blueprints for `InternetArchiveProvider.kt` and `WikisourceProvider.kt`
- Caveats & Edge cases
- Unit test blueprints
Send a message when complete.
