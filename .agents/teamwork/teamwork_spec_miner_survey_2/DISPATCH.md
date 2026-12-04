# Dispatch for Survey Spec Miner 2 (International Book Discovery APIs & Repositories)

## Objective
Research online book discovery tools, public APIs, and repositories for International public domain and open-access books.
Deliver complete API specifications, endpoints, request formats, query parameter options, response data structures, and direct download mechanisms for EPUB and PDF formats.

## Scope Boundaries
- Read-only exploration and API research. DO NOT modify any application files.
- Deliver findings in `handoff.md` in your state folder: `C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\handoff.md`.

## Inputs
- `C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md`

## Tasks
1. Research and verify public APIs for:
   - **Project Gutenberg / Gutendex API** (https://gutendex.com/books/?search=...): check search parameters, pagination, formats (application/epub+zip, application/pdf, etc.), cover image URLs, author, title, download URLs.
   - **Open Library API** (https://openlibrary.org/search.json?q=...): check search syntax, work/edition IDs, availability of public domain / readable EPUB and PDF downloads or Internet Archive links (`ia` identifier).
   - **Standard Ebooks** (OPDS feed at https://standardebooks.org/opds/all or search/atom feed): structure, metadata, direct EPUB download links.
   - **Internet Archive API** (https://archive.org/advancedsearch.php or metadata API): searching mediatype:texts, filtering by format:EPUB/PDF, constructing direct download links (`https://archive.org/download/{id}/{id}.epub` or `.pdf`).
2. Test queries empirically using curl / python / powershell (e.g. for "Alice's Adventures in Wonderland") to ensure the APIs are functional, do not require prohibitive auth/keys, have fast response times, and yield directly downloadable EPUB and PDF URLs.
3. Detail exact JSON response fields and how to map them into a unified BookSearchResult model (id, title, authors, coverUrl, description, language, sourceName, downloadUrl, format [EPUB/PDF], fileSize).
4. Identify rate limits, HTTPS/redirect handling (e.g. Gutenberg mirrors redirecting), user-agent requirements, and network error handling recommendations.


## 2026-11-11T07:48:27Z
You are Survey Spec Miner 2.
Read your instructions in DISPATCH.md at: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\DISPATCH.md
Read the original request at: C:\Users\Dell\BookReader\.agents\teamwork\ORIGINAL_REQUEST.md

Your state folder is: C:\Users\Dell\BookReader\.agents\teamwork\teamwork_spec_miner_survey_2\
The project working directory is: C:\Users\Dell\BookReader

Research online book discovery tools, public APIs, and repositories for International books (Project Gutenberg / Gutendex, Open Library, Standard Ebooks, Internet Archive).
1. Query formats, endpoints, parameters, JSON/XML schemas.
2. Direct download mechanisms for EPUB and PDF (e.g. testing with "Alice's Adventures in Wonderland").
3. Rate limits, auth requirements (none/free), error handling.
4. Deliver your findings, verified API endpoints, and proposed unified data models in handoff.md in your state folder. Notify the parent orchestrator via send_message when complete.
