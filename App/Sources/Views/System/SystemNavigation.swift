import AppKit
import OTMKit
import SwiftUI

/// What the System page can scroll to: its summary, each card by kind
/// (the same across reads, refreshes and searches) and each card's rows.
enum SystemTarget: Hashable {
    case overview
    case card(InfoSection.Kind)
    case row(InfoSection.Kind, Int)

    /// The card a search match is in, or the summary.
    init(cardOf match: SystemReportSearch.Match) {
        self = match.kind.map { .card($0) } ?? .overview
    }
}

/// The System page's place and its jumps. It notes where each card was laid
/// out and which group of cards is at the top as the page scrolls, for the
/// jump bar; jumps to a group or a search's match through the page's
/// `ScrollViewReader`, the match outlined while it's the one gone to and
/// filled for a moment; and while Refresh reads the page again, keeps the
/// card at the top where it was. Only the
/// group at the top, the match and the mark are observed, so scrolling
/// redraws the jump bar only when the group changes, and nothing here runs
/// per tick.
@Observable
@MainActor
final class SystemNavigator {
    /// The page's coordinate space, which card frames are measured in.
    nonisolated static let space = "systemPage"
    /// Room left over a card jumped to.
    nonisolated static let margin: CGFloat = 12

    /// The group of cards at the top of the visible page.
    private(set) var category: SystemCategory?
    /// The search match last gone to, which the jump bar counts from and
    /// the page outlines.
    private(set) var match: SystemReportSearch.Match?
    /// The match filled for a moment after going to it.
    private(set) var mark: SystemReportSearch.Match?

    @ObservationIgnored var proxy: ScrollViewProxy?
    @ObservationIgnored weak var tracker: SystemScrollTrackerView?
    /// The search's matches, as the jump bar last showed them.
    @ObservationIgnored private var matches: [SystemReportSearch.Match] = []
    @ObservationIgnored private var frames: [SystemTarget: CGRect] = [:]
    /// The card Refresh keeps in place, and where its top was.
    @ObservationIgnored private var anchor: (target: SystemTarget, top: CGFloat)?
    @ObservationIgnored private var markTask: Task<Void, Never>?

    // MARK: Following the page

    /// A card's (or the summary's) frame in the page, or nil once it's gone.
    func setFrame(_ frame: CGRect?, of target: SystemTarget) {
        guard frames[target] != frame else { return }
        frames[target] = frame
        if let frame, let anchor, anchor.target == target, abs(frame.minY - anchor.top) > 0.5 {
            // Something above it grew or shrank: scroll by as much.
            self.anchor = (target, frame.minY)
            tracker?.scroll(by: frame.minY - anchor.top)
        }
        follow()
    }

    /// The page scrolled.
    func scrolled() {
        follow()
    }

    private func follow() {
        guard let visible = tracker?.visiblePage else { return }
        let headers = SystemCategory.allCases.compactMap { category in
            let top = InfoSection.Kind.allCases.compactMap { kind in
                SystemCategory(kind) == category ? frames[.card(kind)]?.minY : nil
            }.min()
            return top.map { ScrollSpy.Header(category, top: $0) }
        }
        let next = ScrollSpy.nearestHeader(headers, line: visible.minY + Self.margin)
        if next != category { category = next }
    }

    /// The card at `top` (`ScrollSpy`): with two columns, the newer card to
    /// come up rather than the tail of a long one beside it.
    private func topCard(at top: CGFloat) -> InfoSection.Kind? {
        let cards = InfoSection.Kind.allCases.compactMap { kind in
            frames[.card(kind)].map { ScrollSpy.Card(kind, top: $0.minY, bottom: $0.maxY) }
        }
        return ScrollSpy.current(cards, line: top + 2 * Self.margin)
    }

    // MARK: Groups

    /// Scrolls to the highest card of `category`.
    func jump(to category: SystemCategory) {
        let cards = InfoSection.Kind.allCases.compactMap { kind in
            SystemCategory(kind) == category ? frames[.card(kind)].map { (kind: kind, frame: $0) } : nil
        }
        guard let first = cards.min(by: { $0.frame.minY < $1.frame.minY }) else { return }
        proxy?.scrollTo(SystemTarget.card(first.kind), anchor: .top)
        // A jump at the end may not move the clip view. Read its settled position too.
        DispatchQueue.main.async { [weak self] in self?.follow() }
    }

    /// The group before or after the one at the top, of `categories`.
    func step(by offset: Int, through categories: [SystemCategory]) {
        guard !categories.isEmpty else { return }
        let index = category.flatMap(categories.firstIndex(of:)).map { $0 + offset } ?? (offset > 0 ? 0 : categories.count - 1)
        guard categories.indices.contains(index) else { return }
        jump(to: categories[index])
    }

    // MARK: Search

    /// The search's matches changed (a search, a refresh, identifiers shown).
    func update(matches: [SystemReportSearch.Match]) {
        self.matches = matches
    }

    /// A new search goes to its first match. Clearing it goes back to the
    /// card the last match was in, now among the rest.
    func searchChanged(_ search: SystemReportSearch) {
        matches = search.matches
        if let first = search.matches.first {
            go(to: first)
        } else {
            let last = match
            match = nil
            mark = nil
            guard !search.isActive, let last else { return }
            // After the whole page is back in place.
            DispatchQueue.main.async { [self] in
                proxy?.scrollTo(SystemTarget(cardOf: last), anchor: .top)
                follow()
            }
        }
    }

    /// The match before or after the one last gone to, round the ends.
    func step(match offset: Int) {
        guard !matches.isEmpty else { return }
        let count = matches.count
        let index = match.flatMap(matches.firstIndex(of:)).map { ($0 + offset + count) % count } ?? (offset > 0 ? 0 : count - 1)
        go(to: matches[index])
    }

    /// Where `match` is among the matches, from 1, if it's still one.
    func position(of match: SystemReportSearch.Match?) -> Int? {
        match.flatMap(matches.firstIndex(of:)).map { $0 + 1 }
    }

    private func go(to match: SystemReportSearch.Match) {
        self.match = match
        markTask?.cancel()
        mark = match
        markTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(1.6))
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.6)) { self?.mark = nil }
        }
        // Once the page has laid out what the search shows.
        DispatchQueue.main.async { [self] in
            reveal(match)
            follow()
        }
    }

    /// Scrolls `match` into view, unless its card already is: the card's top
    /// when the card fits, otherwise the row itself in the middle.
    private func reveal(_ match: SystemReportSearch.Match) {
        let card = SystemTarget(cardOf: match)
        let visible = tracker?.visiblePage
        if let frame = frames[card], let visible, visible.insetBy(dx: -1, dy: -1).contains(frame) { return }
        if case let .row(kind, index) = match, let frame = frames[card], let visible, frame.height > visible.height - Self.margin {
            proxy?.scrollTo(SystemTarget.row(kind, index), anchor: .center)
        } else {
            proxy?.scrollTo(card, anchor: .top)
        }
    }

    // MARK: Refresh

    /// Notes the card at the top, so it stays put while Refresh's reads
    /// arrive and cards above it change length. At the very top, the page
    /// simply stays at the top.
    func holdPosition() {
        guard let visible = tracker?.visiblePage, visible.minY > 1, let kind = topCard(at: visible.minY),
              let frame = frames[.card(kind)] else { return }
        anchor = (.card(kind), frame.minY)
    }

    func releasePosition() {
        anchor = nil
    }
}

// MARK: - Cards

extension View {
    /// Makes this card (or the summary) a place the page can jump to and
    /// notes where it's laid out. The jump lands `SystemNavigator.margin`
    /// above its top, so it doesn't butt against the jump bar.
    func systemTarget(_ target: SystemTarget, navigator: SystemNavigator) -> some View {
        background(alignment: .top) {
            Color.clear
                .frame(height: SystemNavigator.margin)
                .alignmentGuide(.top) { $0[.bottom] }
                .id(target)
                .accessibilityHidden(true)
        }
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(SystemNavigator.space)) } action: {
            navigator.setFrame($0, of: target)
        }
        .onDisappear { navigator.setFrame(nil, of: target) }
    }

    /// Outlines a whole card (or the summary) while it's the match a search
    /// has gone to, its words marked in the card's title.
    func systemCardMark(_ match: SystemReportSearch.Match, navigator: SystemNavigator) -> some View {
        modifier(SystemCardMark(match: match, navigator: navigator))
    }
}

/// A whole card's mark. Its own modifier, so only it reads the match and the
/// page around the card isn't drawn again.
private struct SystemCardMark: ViewModifier {
    let match: SystemReportSearch.Match
    let navigator: SystemNavigator

    func body(content: Content) -> some View {
        let onGlass = GraphColors.shared.retro.isGlass
        content
            .environment(\.isCurrentSearchMatch, navigator.match == match)
            .overlay {
                if navigator.match == match {
                    RoundedRectangle(cornerRadius: onGlass ? 8 : 12)
                        .strokeBorder(Color.accentColor.opacity(0.85), lineWidth: 2)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
            }
    }
}

/// The bounds of the row a search has gone to, for its card to outline the
/// whole row, label and value together.
struct MarkedRowKey: PreferenceKey {
    static let defaultValue: [Anchor<CGRect>] = []

    static func reduce(value: inout [Anchor<CGRect>], nextValue: () -> [Anchor<CGRect>]) {
        value += nextValue()
    }
}

extension View {
    /// Reports this cell's bounds while its row is the search's current
    /// match, and underlines the finds in it.
    func markedRow(_ isCurrent: Bool) -> some View {
        environment(\.isCurrentSearchMatch, isCurrent)
            .anchorPreference(key: MarkedRowKey.self, value: .bounds) { isCurrent ? [$0] : [] }
    }

    /// Outlines the current match's row behind this card's rows, across
    /// their full width, filled for a moment (`flashing`) as the search
    /// arrives at it: the outline stays while it's the match gone to, so
    /// "2 of 9" can be told from the other finds marked around it.
    func markedRowBackground(flashing: Bool) -> some View {
        backgroundPreferenceValue(MarkedRowKey.self) { anchors in
            GeometryReader { proxy in
                if !anchors.isEmpty {
                    let row = anchors.map { proxy[$0] }.reduce(CGRect.null) { $0.union($1) }
                    ZStack {
                        if flashing {
                            RoundedRectangle(cornerRadius: 5).fill(Color.accentColor.opacity(0.16))
                        }
                        RoundedRectangle(cornerRadius: 5).strokeBorder(Color.accentColor, lineWidth: 1.5)
                    }
                    .frame(width: proxy.size.width + 12, height: row.height + 6)
                    .position(x: proxy.size.width / 2, y: row.midY)
                    .accessibilityHidden(true)
                }
            }
        }
    }
}

// MARK: - Jump bar

/// Over the System page's cards: "Jump to" and a link to each group of
/// cards, which scrolls the page to it, the group at the top of the page
/// underlined as it scrolls; links within one page, not tabs, since every
/// group stays on it. Previous and Next (⌘↑ and ⌘↓) step from group to
/// group. While searching it says how many matches there are, and Previous
/// and Next (⇧⌘G and ⌘G, or Return in the search field) step through them.
/// The search is named here too, with Clear Search beside it, since a
/// narrow toolbar folds its field away; ⌘F goes to the field.
struct SystemJumpBar: View {
    let navigator: SystemNavigator
    /// The groups with a card on the page: during a search, with a match.
    let categories: [SystemCategory]
    let search: SystemReportSearch
    @Binding var query: String
    /// Puts the cursor in the search field (⌘F).
    var find: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            // A menu in place of the links when the page is too narrow for
            // them. Ahead of the search's count, which gives way first.
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text("Jump to")
                    .font(.explanation)
                    .foregroundStyle(.secondaryText)
                    .fixedSize()
                    .accessibilityHidden(true)
                ViewThatFits(in: .horizontal) {
                    links.fixedSize()
                    menu.fixedSize()
                }
            }
            .layoutPriority(1)
            Spacer(minLength: 0)
            if search.isActive {
                searching
            }
            stepper
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
        .background {
            // No menu item to hang ⌘F on, so a button no one sees.
            Button("Find", action: find)
                .keyboardShortcut("f")
                .opacity(0)
                .frame(width: 0, height: 0)
                .accessibilityHidden(true)
        }
        .onChange(of: search.matches, initial: true) { navigator.update(matches: search.matches) }
        .onChange(of: search.terms) { navigator.searchChanged(search) }
    }

    /// A link to each group, the one at the top of the page underlined.
    private var links: some View {
        HStack(spacing: 2) {
            ForEach(categories) { category in
                JumpLink(title: category.title, isCurrent: category == navigator.category) {
                    navigator.jump(to: category)
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Jump to")
    }

    /// The links as a menu, named by the group at the top of the page and
    /// ticking it, for a page too narrow for them.
    private var menu: some View {
        Menu {
            ForEach(categories) { category in
                Toggle(category.title, isOn: Binding(get: { navigator.category == category }, set: { _ in navigator.jump(to: category) }))
            }
        } label: {
            Text(navigator.category?.title ?? "Groups")
        }
        .help("Scroll to a group of cards. ⌘↑ and ⌘↓ step from one group to the next.")
        .accessibilityLabel("Jump to")
        .accessibilityValue(navigator.category?.title ?? "")
    }

    /// "2 of 9 for “ipv6”" and Clear Search.
    private var searching: some View {
        HStack(spacing: 8) {
            (Text(count).monospacedDigit() + Text(" for \u{201C}\(query.trimmingCharacters(in: .whitespaces))\u{201D}"))
                .font(.explanation)
                .foregroundStyle(.secondaryText)
                .lineLimit(1)
                .truncationMode(.middle)
            Button("Clear Search") {
                query = ""
            }
            .controlSize(.small)
            .keyboardShortcut(.cancelAction)
            .fixedSize()
            .help("Clear the search and show every card again (Esc)")
        }
        .frame(maxWidth: 360, alignment: .trailing)
        .fixedSize(horizontal: false, vertical: true)
    }

    /// "2 of 9", "9 matches", "No matches".
    private var count: String {
        let total = search.matches.count
        guard total > 0 else { return "No matches" }
        if let position = navigator.position(of: navigator.match) { return "\(position) of \(total)" }
        return total == 1 ? "1 match" : "\(total) matches"
    }

    private var stepper: some View {
        let searching = search.isActive
        let none = searching ? search.matches.isEmpty : categories.isEmpty
        return ControlGroup {
            Button {
                if searching { navigator.step(match: -1) } else { navigator.step(by: -1, through: categories) }
            } label: {
                Image(systemName: "chevron.up")
            }
            .keyboardShortcut(searching ? KeyboardShortcut("g", modifiers: [.command, .shift]) : KeyboardShortcut(.upArrow, modifiers: .command))
            .help(searching ? "Previous match (⇧⌘G)" : "Previous group of cards (⌘↑)")
            .accessibilityLabel(searching ? "Previous match" : "Previous group")
            Button {
                if searching { navigator.step(match: 1) } else { navigator.step(by: 1, through: categories) }
            } label: {
                Image(systemName: "chevron.down")
            }
            .keyboardShortcut(searching ? KeyboardShortcut("g", modifiers: .command) : KeyboardShortcut(.downArrow, modifiers: .command))
            .help(searching ? "Next match (⌘G or Return)" : "Next group of cards (⌘↓)")
            .accessibilityLabel(searching ? "Next match" : "Next group")
        }
        .disabled(none)
        .fixedSize()
    }
}

/// A group in the jump bar: plain text that scrolls the page to the group,
/// underlined in the accent colour while it's the group at the top of the
/// page. It changes only as the page scrolls past a group, never per tick.
private struct JumpLink: View {
    var title: String
    var isCurrent: Bool
    var action: () -> Void
    @State private var isHovering = false

    var body: some View {
        Button(action: action) {
            // Room for the bold title whichever is current, so the links
            // don't shift as the page scrolls.
            Text(title)
                .fontWeight(.semibold)
                .hidden()
                .overlay {
                    Text(title)
                        .fontWeight(isCurrent ? .semibold : .regular)
                        .foregroundStyle(isCurrent || isHovering ? AnyShapeStyle(.primary) : AnyShapeStyle(.secondaryText))
                }
                .padding(.horizontal, 6)
                .padding(.top, 3)
                .padding(.bottom, 7)
                .overlay(alignment: .bottom) {
                    Capsule()
                        .fill(isCurrent ? AnyShapeStyle(Color.accentColor) : AnyShapeStyle(.tertiaryText))
                        .frame(height: 2)
                        .padding(.horizontal, 6)
                        .opacity(isCurrent || isHovering ? 1 : 0)
                }
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { isHovering = $0 }
        .help("Scroll to the \(title) cards. ⌘↑ and ⌘↓ step from one group to the next.")
        .accessibilityAddTraits(isCurrent ? .isSelected : [])
        .accessibilityHint("Scrolls the page to its \(title) cards")
    }
}

// MARK: - Scrolling

/// Sits behind the System page's content to follow its scroll view: where
/// the visible part is in page coordinates, and a nudge to keep a card in
/// place while Refresh changes what's above it.
struct SystemScrollTracker: NSViewRepresentable {
    let navigator: SystemNavigator

    func makeNSView(context: Context) -> SystemScrollTrackerView {
        let view = SystemScrollTrackerView()
        view.navigator = navigator
        navigator.tracker = view
        return view
    }

    func updateNSView(_ view: SystemScrollTrackerView, context: Context) {
        view.navigator = navigator
        navigator.tracker = view
    }
}

final class SystemScrollTrackerView: NSView {
    var navigator: SystemNavigator?
    private weak var clip: NSClipView?

    override var isFlipped: Bool { true }

    override func hitTest(_ point: NSPoint) -> NSView? {
        nil
    }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        followScrolling()
    }

    override func layout() {
        super.layout()
        followScrolling()
    }

    /// Watches the page's clip view; only scrolling calls back.
    private func followScrolling() {
        let clip = window == nil ? nil : enclosingScrollView?.contentView
        guard clip !== self.clip else { return }
        let center = NotificationCenter.default
        center.removeObserver(self)
        self.clip = clip
        guard let clip else { return }
        clip.postsBoundsChangedNotifications = true
        center.addObserver(self, selector: #selector(pageScrolled), name: NSView.boundsDidChangeNotification, object: clip)
        navigator?.scrolled()
    }

    @objc private func pageScrolled(_ notification: Notification) {
        navigator?.scrolled()
    }

    /// The part of the page in view, in the page's coordinates (this view
    /// spans the page), below any inset the window's toolbar takes.
    var visiblePage: CGRect? {
        guard let clip else { return nil }
        var rect = convert(clip.bounds, from: clip)
        let inset = clip.contentInsets.top
        rect.origin.y += inset
        rect.size.height -= inset
        return rect
    }

    /// Scrolls the page by `distance` points, down the page when positive.
    func scroll(by distance: CGFloat) {
        guard let clip, let scrollView = enclosingScrollView else { return }
        var bounds = clip.bounds
        bounds.origin.y += clip.isFlipped ? distance : -distance
        clip.scroll(to: clip.constrainBoundsRect(bounds).origin)
        scrollView.reflectScrolledClipView(clip)
    }
}
