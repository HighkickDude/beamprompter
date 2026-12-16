import SwiftUI

struct ReadingSurface: UIViewRepresentable {
    let passage: Passage
    let cursor: Int
    let fontSize: CGFloat
    let cueScale: CGFloat
    let margin: CGFloat
    let eyeLine: CGFloat
    let onDrag: (Bool) -> Void
    let onJump: (Int) -> Void

    func makeUIView(context: Context) -> Reader {
        let view = Reader(usingTextLayoutManager: false)
        view.isEditable = false
        view.isSelectable = false
        view.backgroundColor = .clear
        view.showsVerticalScrollIndicator = false
        view.contentInsetAdjustmentBehavior = .never
        view.delegate = view
        view.addGestureRecognizer(UITapGestureRecognizer(target: view, action: #selector(Reader.tap(_:))))
        return view
    }

    func updateUIView(_ view: Reader, context: Context) {
        let old = view.options
        view.options = self
        if old?.fontSize != fontSize || old?.cueScale != cueScale || old?.margin != margin ||
            old?.eyeLine != eyeLine || old?.passage.text != passage.text {
            view.render()
        } else if old?.cursor != cursor {
            view.highlight(previous: old?.cursor)
            view.follow(animated: true)
        }
    }

    final class Reader: UITextView, UITextViewDelegate {
        var options: ReadingSurface?
        private var previousSize = CGSize.zero
        private var manualScroll = false
        private let active = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1)
        private let cue = UIColor(red: 0.98, green: 0.75, blue: 0.14, alpha: 1)

        override func layoutSubviews() {
            super.layoutSubviews()
            guard bounds.size != previousSize, bounds.width > 0 else { return }
            previousSize = bounds.size
            render()
        }

        func render() {
            guard let options, bounds.width > 0 else { return }
            let inset = min(options.margin, max(0, (bounds.width - 180) / 2))
            textContainerInset = UIEdgeInsets(top: bounds.height, left: inset, bottom: bounds.height, right: inset)
            let style = NSMutableParagraphStyle()
            style.lineSpacing = options.fontSize * 0.14
            style.paragraphSpacing = options.fontSize * 0.2
            let content = NSMutableAttributedString(string: options.passage.text, attributes: [
                .font: UIFont.systemFont(ofSize: options.fontSize, weight: .semibold),
                .foregroundColor: UIColor.white,
                .paragraphStyle: style
            ])
            for range in options.passage.cues {
                content.addAttributes([.font: UIFont.italicSystemFont(ofSize: options.fontSize * options.cueScale),
                                       .foregroundColor: cue], range: range)
            }
            attributedText = content
            highlight(previous: nil)
            follow(animated: false)
        }

        func highlight(previous: Int?) {
            guard let options, options.passage.words.indices.contains(options.cursor) else { return }
            let words = options.passage.words
            let first = min(previous ?? 0, options.cursor)
            let last = max(previous ?? 0, options.cursor)
            textStorage.beginEditing()
            for i in first...last {
                let color = i == options.cursor ? active : (i < options.cursor ? UIColor.white.withAlphaComponent(0.52) : .white)
                textStorage.addAttribute(.foregroundColor, value: color, range: words[i].range)
            }
            textStorage.endEditing()
        }

        func follow(animated: Bool) {
            guard !manualScroll, let options, options.passage.words.indices.contains(options.cursor) else { return }
            let word = options.passage.words[options.cursor]
            let glyph = layoutManager.glyphIndexForCharacter(at: word.range.location)
            let line = layoutManager.lineFragmentRect(forGlyphAt: glyph, effectiveRange: nil)
            let y = line.midY + textContainerInset.top - options.eyeLine * bounds.height
            setContentOffset(CGPoint(x: 0, y: y), animated: animated && !UIAccessibility.isReduceMotionEnabled)
        }

        @objc func tap(_ gesture: UITapGestureRecognizer) {
            guard let options else { return }
            var point = gesture.location(in: self)
            point.x -= textContainerInset.left
            point.y -= textContainerInset.top
            let index = layoutManager.characterIndex(for: point, in: textContainer,
                                                       fractionOfDistanceBetweenInsertionPoints: nil)
            if let word = options.passage.words.firstIndex(where: { NSLocationInRange(index, $0.range) }) {
                options.onJump(word)
            }
        }

        func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
            manualScroll = true
            options?.onDrag(true)
        }

        func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
            if !decelerate { finishDrag() }
        }

        func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) { finishDrag() }

        private func finishDrag() {
            guard let options else { return }
            let point = CGPoint(x: 1, y: contentOffset.y + bounds.height * options.eyeLine - textContainerInset.top)
            let glyph = layoutManager.glyphIndex(for: point, in: textContainer)
            var line = NSRange()
            layoutManager.lineFragmentRect(forGlyphAt: glyph, effectiveRange: &line)
            let range = layoutManager.characterRange(forGlyphRange: line, actualGlyphRange: nil)
            let words = options.passage.words
            let next = words.firstIndex { $0.range.location >= range.location } ?? max(0, words.count - 1)
            manualScroll = false
            options.onDrag(false)
            options.onJump(next)
            if next == options.cursor { follow(animated: true) }
        }
    }
}
