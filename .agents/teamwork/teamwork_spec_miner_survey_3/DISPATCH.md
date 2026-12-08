# Dispatch for Survey Spec Miner 3 (Vietnamese Book Discovery APIs, Repositories & ADB Environment)

## Objective
Research online book discovery tools, public APIs, repositories, and open sources for Vietnamese books (literature, classics, and popular titles). Also check ADB environment and device connectivity.
Deliver complete API specifications, endpoints, query parameters, response structures, and direct download mechanisms for EPUB and PDF formats.

## Scope Boundaries
- Read-only exploration and API research. DO NOT modify any application files.
- Deliver findings in `handoff.md` in your state folder: `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_3\handoff.md`.

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- Target search queries: "Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều"

## Tasks
1. Investigate and test sources for Vietnamese books:
   - **Internet Archive (archive.org)** with Vietnamese filters: e.g. search query `language:vie` or `language:vietnamese` or searching Vietnamese titles in mediatype:texts. Check if "Kim Vân Kiều" / "Truyện Kiều" / "Đắc nhân tâm" exist on Archive.org with downloadable EPUB/PDF.
   - **Open Library**: Vietnamese language books (`language:vie`), check metadata and direct borrow/download links (`ia` field).
   - **Project Gutenberg / Gutendex**: Vietnamese catalog (Gutendex `languages=vi`).
   - **Vietnamese digital libraries / open repositories / OPDS feeds**:
     - Check available open Vietnamese book repositories, public domain archives, or APIs.
     - E.g., Wikisource Vietnamese (vi.wikisource.org API) / export tools, or public OPDS/REST catalogs.
     - Test searching "Truyện Kiều" / "Kim Vân Kiều" and "Đắc nhân tâm".
2. Empirically verify downloads:
   - Run tests to retrieve real search results for "Đắc nhân tâm" and "Kim Vân Kiều" / "Truyện Kiều".
   - Confirm that valid EPUB or PDF files can be downloaded directly via HTTP/HTTPS without login/CAPTCHA.
3. Check the device & build environment:
   - Check `adb devices` to detect if the iQOO device (or emulator) is connected, note its device ID and status.
   - Check gradle wrapper availability (`./gradlew --version` or `gradlew.bat`).
4. Detail the exact API specs, request endpoints, response schemas, and unified mapping for Vietnamese sources.


## 2026-11-11T07:48:40Z
You are Survey Spec Miner 3.
Read your instructions in DISPATCH.md at: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_3\DISPATCH.md
Read the original request at: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md

Your state folder is: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_3\
The project working directory is: C:\Users\Dell\BookReader

Research online book discovery tools, public APIs, repositories, and open sources for Vietnamese books (literature, classics, and popular titles like "Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều"). Also check ADB environment and device connectivity.
1. Public APIs/sources for Vietnamese books (Internet Archive Vietnamese collection, Open Library, Wikisource, open digital libraries/OPDS).
2. Empirically verify search and direct EPUB/PDF download links for "Kim Vân Kiều" / "Truyện Kiều" and "Đắc nhân tâm".
3. Check `adb devices` for connected iQOO device status and `gradlew --version`.
4. Deliver your findings, verified endpoints, download flows, and device status in handoff.md in your state folder. Notify the parent orchestrator via send_message when complete.
