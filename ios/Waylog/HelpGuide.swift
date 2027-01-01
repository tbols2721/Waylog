import SwiftUI

/// Same immutable JSON asset bundled by Android. Help never opens the network or reads history.
struct HelpArticle: Decodable, Identifiable {
    let id: String
    let group: String
    let title: String
    let platforms: [String]
    let path: String
    let steps: [String]
    let limits: String
    let keywords: String

    func matches(_ query: String) -> Bool {
        let haystack = ([group,title,path]+steps+[limits,keywords]).joined(separator:" ").lowercased()
        return query.lowercased().split(whereSeparator: { $0.isWhitespace }).allSatisfy {
            haystack.contains(String($0))
        }
    }
}

struct HelpCatalog: Decodable {
    let schema: Int
    let articles: [HelpArticle]

    static func load(bundle: Bundle = .main) throws -> [HelpArticle] {
        guard let url = bundle.url(forResource:"help-guide",withExtension:"json") else {
            throw CocoaError(.fileNoSuchFile)
        }
        // Fixed bundled file, bounded before decoding.
        let handle = try FileHandle(forReadingFrom:url)
        defer { try? handle.close() }
        guard let data = try handle.read(upToCount:131073), data.count <= 131072 else {
            throw CocoaError(.fileReadCorruptFile)
        }
        let catalog = try JSONDecoder().decode(HelpCatalog.self,from:data)
        guard catalog.schema == 1, (1...80).contains(catalog.articles.count),
            Set(catalog.articles.map(\.id)).count == catalog.articles.count else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return catalog.articles.filter { $0.platforms.contains("ios") }
    }
}

struct HelpGuideView: View {
    let articles = (try? HelpCatalog.load()) ?? []
    @State private var query: String
    init(query: String = "") { _query = State(initialValue:query) }
    var filtered: [HelpArticle] { articles.filter { $0.matches(query) } }
    var groups: [String] {
        filtered.reduce(into:[]) { result, article in
            if !result.contains(article.group) { result.append(article.group) }
        }
    }

    var body: some View {
        List {
            Section {
                Text("Learn Waylog at your own pace. This guide is stored on your phone and works offline.")
                    .font(.body)
                TextField("Search help",text:$query)
                    .accessibilityIdentifier("helpQuery")
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .frame(minHeight:44)
                    .onChange(of:query) { _, value in
                        if value.count > 120 { query = String(value.prefix(120)) }
                    }
            }
            if articles.isEmpty {
                Text("The bundled guide is unavailable in this build.")
            } else if filtered.isEmpty {
                Text("No matching guides. Try another search.")
            } else {
                ForEach(groups,id:\.self) { group in
                    Section(group) {
                        ForEach(filtered.filter { $0.group == group }) { article in
                            NavigationLink {
                                HelpArticleView(article:article)
                            } label: {
                                Text(article.title).frame(minHeight:44,alignment:.leading)
                            }.accessibilityIdentifier("help."+article.id)
                        }
                    }
                }
            }
        }.scrollDismissesKeyboard(.interactively).navigationTitle("Help & guide")
    }
}

private struct HelpArticleView: View {
    let article: HelpArticle
    var body: some View {
        List {
            Section { Text(article.title).font(.title2.bold()).accessibilityAddTraits(.isHeader) }
            Section("Where to find it") { Text(article.path) }
            Section("Steps") {
                ForEach(Array(article.steps.enumerated()),id:\.offset) { index, step in
                    Text("\(index+1). \(step)")
                }
            }
            Section("What to know") { Text(article.limits) }
        }.navigationTitle(article.title)
            .navigationBarTitleDisplayMode(.inline)
    }
}
