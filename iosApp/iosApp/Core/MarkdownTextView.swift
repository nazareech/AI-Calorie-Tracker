import SwiftUI

/// Renders Markdown-formatted AI responses (chat messages and weekly digests) with
/// block-level layout (headings, nested bullets, numbered lists, paragraphs, code blocks,
/// horizontal rules) and inline styling (`**bold**`, `*italic*`, `` `code` ``) with safe
/// plain-text fallback on malformed Markdown.
struct MarkdownTextView: View {
    let markdown: String
    var baseFont: Font = .body
    var textColor: Color = .primary
    var accentColor: Color = .accentColor

    private enum Block {
        case heading(level: Int, text: String)
        case bullet(indentLevel: Int, text: String)
        case numbered(indentLevel: Int, marker: String, text: String)
        case codeBlock(String)
        case divider
        case paragraphBreak
        case paragraph(String)
    }

    private var blocks: [Block] {
        Self.parseBlocks(markdown)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            ForEach(Array(blocks.enumerated()), id: \.offset) { index, block in
                renderBlock(block, isFirst: index == 0)
            }
        }
        .foregroundStyle(textColor)
        .fixedSize(horizontal: false, vertical: true)
        .textSelection(.enabled)
    }

    @ViewBuilder
    private func renderBlock(_ block: Block, isFirst: Bool) -> some View {
        switch block {
        case .heading(let level, let text):
            inlineMarkdownText(text)
                .font(headingFont(for: level))
                .padding(.top, isFirst ? 0 : (level <= 2 ? 6 : 4))

        case .bullet(let indentLevel, let text):
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text(indentLevel == 0 ? "•" : "◦")
                    .font(baseFont.bold())
                    .foregroundStyle(accentColor)
                inlineMarkdownText(text)
                    .font(baseFont)
                    .multilineTextAlignment(.leading)
            }
            .padding(.leading, CGFloat(indentLevel) * 14)

        case .numbered(let indentLevel, let marker, let text):
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text(marker)
                    .font(baseFont.weight(.semibold))
                    .foregroundStyle(accentColor)
                    .monospacedDigit()
                inlineMarkdownText(text)
                    .font(baseFont)
                    .multilineTextAlignment(.leading)
            }
            .padding(.leading, CGFloat(indentLevel) * 14)

        case .codeBlock(let code):
            Text(code)
                .font(.system(.footnote, design: .monospaced))
                .foregroundStyle(textColor)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(10)
                .background(Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: 8))

        case .divider:
            Divider()
                .padding(.vertical, 2)

        case .paragraphBreak:
            Spacer()
                .frame(height: 4)

        case .paragraph(let text):
            inlineMarkdownText(text)
                .font(baseFont)
                .multilineTextAlignment(.leading)
        }
    }

    private func headingFont(for level: Int) -> Font {
        switch level {
        case 1:
            return .title3.bold()
        case 2:
            return .headline
        default:
            return .subheadline.bold()
        }
    }

    private func inlineMarkdownText(_ text: String) -> Text {
        let options = AttributedString.MarkdownParsingOptions(
            interpretedSyntax: .inlineOnlyPreservingWhitespace
        )
        if let attributed = try? AttributedString(markdown: text, options: options) {
            return Text(attributed)
        }
        return Text(text)
    }

    private static func parseBlocks(_ raw: String) -> [Block] {
        let normalized = raw.replacingOccurrences(of: "\r\n", with: "\n")
        let lines = normalized.components(separatedBy: "\n")
        var result: [Block] = []
        var inCodeBlock = false
        var codeBuffer: [String] = []

        for rawLine in lines {
            let trimmed = rawLine.trimmingCharacters(in: .whitespaces)

            if trimmed.hasPrefix("```") {
                if inCodeBlock {
                    let codeText = codeBuffer.joined(separator: "\n")
                    if !codeText.isEmpty {
                        result.append(.codeBlock(codeText))
                    }
                    codeBuffer.removeAll()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                }
                continue
            }

            if inCodeBlock {
                codeBuffer.append(rawLine)
                continue
            }

            if trimmed.isEmpty {
                if let last = result.last {
                    switch last {
                    case .paragraphBreak:
                        break
                    default:
                        result.append(.paragraphBreak)
                    }
                }
                continue
            }

            if isHorizontalRule(trimmed) {
                result.append(.divider)
                continue
            }

            if let heading = parseHeading(trimmed) {
                result.append(.heading(level: heading.level, text: heading.text))
                continue
            }

            let indentSpaces = countLeadingIndentSpaces(rawLine)
            let indentLevel = min(3, indentSpaces / 2)

            if let bulletText = parseBullet(trimmed) {
                result.append(.bullet(indentLevel: indentLevel, text: bulletText))
                continue
            }

            if let numbered = parseNumberedItem(trimmed) {
                result.append(.numbered(indentLevel: indentLevel, marker: numbered.marker, text: numbered.text))
                continue
            }

            result.append(.paragraph(trimmed))
        }

        if inCodeBlock, !codeBuffer.isEmpty {
            result.append(.codeBlock(codeBuffer.joined(separator: "\n")))
        }

        while case .paragraphBreak = result.last {
            result.removeLast()
        }

        return result
    }

    private static func countLeadingIndentSpaces(_ line: String) -> Int {
        var count = 0
        for char in line {
            if char == " " {
                count += 1
            } else if char == "\t" {
                count += 2
            } else {
                break
            }
        }
        return count
    }

    private static func isHorizontalRule(_ trimmed: String) -> Bool {
        let stripped = trimmed.replacingOccurrences(of: " ", with: "")
        guard stripped.count >= 3 else { return false }
        return stripped.allSatisfy { $0 == "-" }
            || stripped.allSatisfy { $0 == "*" }
            || stripped.allSatisfy { $0 == "_" }
    }

    private static func parseHeading(_ trimmed: String) -> (level: Int, text: String)? {
        var hashes = 0
        for char in trimmed {
            if char == "#" {
                hashes += 1
            } else {
                break
            }
        }
        guard (1...6).contains(hashes) else { return nil }
        let remainder = trimmed.dropFirst(hashes)
        guard remainder.first == " " else { return nil }
        let title = remainder.trimmingCharacters(in: .whitespaces)
        guard !title.isEmpty else { return nil }
        return (hashes, title)
    }

    private static func parseBullet(_ trimmed: String) -> String? {
        for prefix in ["- ", "* ", "• "] {
            if trimmed.hasPrefix(prefix) {
                return String(trimmed.dropFirst(prefix.count))
            }
        }
        return nil
    }

    private static func parseNumberedItem(_ trimmed: String) -> (marker: String, text: String)? {
        var idx = trimmed.startIndex
        while idx < trimmed.endIndex, trimmed[idx].isNumber {
            idx = trimmed.index(after: idx)
        }
        guard idx > trimmed.startIndex, idx < trimmed.endIndex else { return nil }
        let delimiter = trimmed[idx]
        guard delimiter == "." || delimiter == ")" else { return nil }
        let afterDelimiter = trimmed.index(after: idx)
        guard afterDelimiter < trimmed.endIndex, trimmed[afterDelimiter] == " " else { return nil }
        let marker = String(trimmed[..<afterDelimiter])
        let contentStart = trimmed.index(after: afterDelimiter)
        let content = String(trimmed[contentStart...]).trimmingCharacters(in: .whitespaces)
        guard !content.isEmpty else { return nil }
        return (marker, content)
    }
}
