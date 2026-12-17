# Codilux

**English** | [Tiếng Việt](README.md) | [Official Website](https://minhquanhaa25-debug.github.io/Codilux/) · [Releases](https://github.com/minhquanhaa25-debug/Codilux/releases) · [Apache-2.0 License](LICENSE)

An open-source ebook reader for Android, iOS (beta) and Windows (beta), with a liquid glass interface.

## Preview

![Codilux demo](docs/media/demo.gif)

[▶ Full demo video (31s, with sound)](docs/media/demo.mp4)

| Library | Book details | Reading |
| --- | --- | --- |
| <img src="docs/media/library.jpg" width="220"> | <img src="docs/media/book-detail.jpg" width="220"> | <img src="docs/media/reader.jpg" width="220"> |

## Features

- Read EPUB, PDF, CBZ, FB2 and TXT right on your device
- Search for books online from multiple open sources: Gutenberg, Internet Archive, Open Library, OpenStax, Standard Ebooks and Wikisource
- On-device AI: search suggestions and keyword extraction, with no data sent to the cloud
- Bookshelf, genres, reading progress and continue reading
- Text-to-speech (offline TTS)
- Library backup and sync

## Requirements

- Android 14 or later (or Android 7+ with Codilux Lite)
- iOS 16 or later: [iOS 1.0 beta](https://github.com/minhquanhaa25-debug/Codilux/releases/tag/ios-v1.0-beta) (`.ipa` and Simulator `.zip` in Releases)
- Windows 10/11 (64-bit): beta 1.8.0, a portable zip in Releases

## Download

Go to Releases and download the APK for each version:
https://github.com/minhquanhaa25-debug/Codilux/releases

### Windows (beta 1.8.0, 64-bit)

Download `Codilux-Windows-1.8.0-beta.zip` from the [windows-v1.8.0-beta](https://github.com/minhquanhaa25-debug/Codilux/releases/tag/windows-v1.8.0-beta) release, extract it and run `Codilux.exe`. It is a portable build (no installer, runtime included) and is unsigned, so SmartScreen may warn you on first launch.

### Codilux Lite (low-end devices)

`Codilux-Lite-1.3.apk` is for old or low-end devices (Android 7+, including 32-bit ones such as the Galaxy J7 Prime): every feature and screen is kept, but heavy blur/shader glass is replaced by lightweight gradient surfaces, animations are toned down and loading is kept lean. The Lite edition has its own version line, currently 1.3.

## Build

./gradlew :app:assembleRelease

The APK is located at app/build/outputs/apk/release/app-release.apk.

## Version history

- v1.0-beta: the first beta
- v1.0: the most complete 1.0 release (beta)
- v1.5.2: the best 1.5.2 release
- v1.6.0: release 1.6.0
- v1.7.7: the previous release
- v1.8.0: Codilux Liquid Glass 120Hz, SimpMusic-style navigation bar (My Books / Suggestions), new icon
- v1.8.3.1
- v1.8.3.2
- Windows 1.8.0 beta: the first Windows release (64-bit, portable, 08/12/2026)
- v1.9.0: the official Android release (10/12/2026)
- Codilux Lite 1.3: the official low-end edition (09/12/2026)
- v1.9.5: new Editorial Ink icon, Liquid Glass, TTS & library sync refinements (17/12/2026)
- iOS 1.0 beta: SwiftUI port for iPhone with Simulator build (17/12/2026)

## License

Released under the **Apache License 2.0** — see [LICENSE](LICENSE) and third-party attributions in [NOTICE](NOTICE).

### What's new in 1.9.0

- **Mèo Mực** - an ink-cat pixel companion across the main tabs and inside the reader: it roams the page, can be dragged, flung, petted and chatted with. Chat history persists between sessions.
- **Mèo Mực as a mini agent** - understands Vietnamese commands to open the library, store, settings, go home, search a book, turn the page or close the book.
- **Liquid Glass refinements** - a continuous specular rim, subtle chromatic dispersion, corner glow and caustic band; the book detail sheet settles into real glass without the one-frame pop.
- **Smoother page curl** - half-resolution curl textures, a single under-page capture and separate front/under caches; an aborted curl now fades out instead of snapping.
- **Page-turn sound** - a soft paper flip for EPUB, PDF and comics.
- **TTS** - model weights are preloaded when a book opens and kept for the reading session, with more natural sentence and comma pauses.
- **Library** - fewer dropped frames while scrolling and opening the book detail sheet.

## Notes

- The app is under development and may still contain bugs.
- Only download APKs from the official Releases page.
