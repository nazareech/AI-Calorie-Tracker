import SwiftUI
import UniformTypeIdentifiers

struct JsonBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    static var writableContentTypes: [UTType] { [.json] }

    var jsonText: String

    init(jsonText: String = "") {
        self.jsonText = jsonText
    }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents,
              let text = String(data: data, encoding: .utf8) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        self.jsonText = text
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        let data = Data(jsonText.utf8)
        return FileWrapper(regularFileWithContents: data)
    }
}
