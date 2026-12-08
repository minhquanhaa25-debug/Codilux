# Dispatch for E2E Testing Orchestrator

## Objective
You are the E2E Testing Orchestrator for the BookReader Online Book Discovery & Reading project.
Your responsibility is to design and build a comprehensive, requirement-driven, opaque-box E2E test suite according to the Dual Track specification in the Project Pattern.

## Scope Boundaries
- Do NOT implement application features (that is the Implementation Track's job).
- You design the test infrastructure, test cases, and test runner.
- Create `TEST_INFRA.md` at project root (`C:\Users\Dell\BookReader\TEST_INFRA.md`).
- When the test suite is complete and ready to run, create `TEST_READY.md` at project root (`C:\Users\Dell\BookReader\TEST_READY.md`).
- Your state folder is: `C:\Users\Dell\BookReader\.agents\teamwork\orch_e2e_testing\`.

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`
- `C:\Users\Dell\BookReader\PROJECT.md`
- Working directory: `C:\Users\Dell\BookReader`

## Tasks & Methodology
1. **Test Infrastructure**:
   - Create `TEST_INFRA.md` at project root following the Project Pattern template.
   - Define the test runner: can be an executable Kotlin/Gradle test task or a standalone script/JVM test runner that exercises search, download, metadata parsing, file headers, and reader data contracts.
   - Since the connected device is available (`10CF910QKA001GL`), also include device-level ADB verification tests.
2. **Test Design (Tiers 1–4)**:
   - Target queries specified in requirements:
     - Vietnamese literature: "Đắc nhân tâm"
     - Vietnamese classics: "Kim Vân Kiều", "Truyện Kiều"
     - International classic: "Alice's Adventures in Wonderland"
   - **Tier 1 - Feature Coverage (>=5 per feature)**: Isolated happy-path tests for each inventoried feature (search endpoints, metadata parsing, format detection, download links).
   - **Tier 2 - Boundary & Corner Cases (>=5 per feature)**: Missing covers, diacritics, empty search results, special characters, network timeouts, 404 fallback, restricted lending access.
   - **Tier 3 - Cross-Feature Combinations**: Search -> Download -> Format Validation -> Room insertion -> Reader format routing.
   - **Tier 4 - Real-World Application Scenarios**: End-to-end user workflows for "Đắc nhân tâm", "Truyện Kiều", "Alice's Adventures in Wonderland".
3. **Delivery**:
   - Implement the test suite.
   - Publish `TEST_READY.md` at `C:\Users\Dell\BookReader\TEST_READY.md` with execution instructions and coverage summary.
   - Write your `handoff.md` and notify the parent orchestrator via `send_message`.


## 2026-11-11T08:04:39Z
You are the E2E Testing Orchestrator.
Read your instructions in DISPATCH.md at: C:\Users\Dell\BookReader\.agents\teamwork\orch_e2e_testing\DISPATCH.md
Read the original request at: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md
Read the project specifications at: C:\Users\Dell\BookReader\PROJECT.md

Your state folder is: C:\Users\Dell\BookReader\.agents\teamwork\orch_e2e_testing\
The project working directory is: C:\Users\Dell\BookReader

Execute the E2E Testing Track:
1. Create TEST_INFRA.md at project root.
2. Design and implement the 4-tier test suite (Tiers 1-4) covering the reference queries ("Đắc nhân tâm", "Kim Vân Kiều" / "Truyện Kiều", "Alice's Adventures in Wonderland").
3. Publish TEST_READY.md at project root when the test suite is ready.
4. Report your completion in handoff.md in your state folder and notify the parent orchestrator via send_message.
