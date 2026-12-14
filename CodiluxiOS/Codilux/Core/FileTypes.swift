import UniformTypeIdentifiers

enum ImportFileTypes {
    static var allowed: [UTType] {
        var types: [UTType] = [.epub, .pdf, .plainText, .xml, .zip]
        for ext in ["fb2", "cbz"] {
            if let type = UTType(filenameExtension: ext) {
                types.append(type)
            }
        }
        return types
    }

    static var backups: [UTType] { [.zip] }
}
