import SwiftUI
import Foundation

// Read-only, constant memory per saved place. Keep no raw points after the day's query.
struct DayVisit: Identifiable {
    var id:UUID {place.id}
    var place: Place
    var episodes=0,seconds=0.0
    var inside=false
}
struct ObservedDay {
    var samples=0,breaks=0,seconds=0.0,meters=0.0
    var visits:[DayVisit]
    var activities=[String:Int]()
    private var previous:Point?, segmentMeters=0.0, segmentSeconds=0.0
    private var gap=false
    private var privatePlaces:[Place]
    init(_ places:[Place]) {
        visits=places.filter{$0.privacy==0}.map{DayVisit(place:$0)}
        privatePlaces=places.filter{$0.privacy>0}
    }
    mutating func endSegment() {
        if segmentSeconds>0 {
            let label=Analysis.mode(segmentMeters/segmentSeconds)
            activities[label,default:0]+=1
        }
        segmentMeters=0;segmentSeconds=0
    }
    mutating func add(_ point:Point) {
        if privatePlaces.contains(where:{$0.contains(point)}) {gap=true;return}
        let joined = !gap && (previous.map{point.joins($0)} ?? false)
        let elapsed=joined ? point.date.timeIntervalSince(previous!.date) : 0
        if joined,let previous {
            let d=point.distance(previous)
            seconds+=elapsed;meters+=d;segmentSeconds+=elapsed;segmentMeters+=d
        } else if previous != nil {breaks+=1;endSegment()}
        for i in visits.indices {
            let inside=visits[i].place.contains(point)
            if inside {
                if joined && visits[i].inside {visits[i].seconds+=elapsed}
                else {visits[i].episodes+=1}
            }
            visits[i].inside=inside
        }
        samples+=1;previous=point;gap=false
    }
    mutating func finish() {endSegment();previous=nil}
    func matches(_ query:String)->Bool {
        visits.contains{$0.episodes>0 && $0.place.name.localizedCaseInsensitiveContains(query)} ||
        activities.keys.contains{$0.localizedCaseInsensitiveContains(query)}
    }
    static func range(_ date:Date,calendar:Calendar = .current)->Period {
        let start=calendar.startOfDay(for:date),end=calendar.date(byAdding:.day,value:1,to:start)!
        return .init(start:start,end:end,title:start.formatted(date:.abbreviated,time:.omitted))
    }
}
struct DayExplorerView: View {
    @EnvironmentObject var log: Recorder
    let closeMapOverlay:()->Void
    @State private var day=Calendar.current.startOfDay(for:Date())
    @State private var summary:ObservedDay?
    @State private var error=false
    @State private var term=""
    @State private var search:DayQuery?
    var body: some View {
        List {
            Section("Browse days") {
                DatePicker("Jump to date",selection:$day,displayedComponents:.date)
                    .accessibilityIdentifier("dayExplorerCalendar")
                ScrollView(.horizontal) {
                    HStack {
                        ForEach(-3...3,id:\.self){ offset in
                            if let date=Calendar.current.date(byAdding:.day,value:offset,to:day) {
                                Button {
                                    day=Calendar.current.startOfDay(for:date)
                                } label:{
                                    VStack {Text(date,format:.dateTime.weekday(.abbreviated));Text(date,format:.dateTime.day())}
                                        .font(.caption).frame(minWidth:44,minHeight:44)
                                }.buttonStyle(.bordered)
                                 .accessibilityLabel(date.formatted(date:.complete,time:.omitted))
                                 .accessibilityAddTraits(offset==0 ? .isSelected : [])
                            }
                        }
                    }
                }
                Text(day,format:.dateTime.weekday(.wide).day().month().year())
                    .accessibilityIdentifier("selectedHistoryDay")
            }
            Section("Search across years") {
                TextField("Saved place or estimated activity",text:$term)
                    .accessibilityIdentifier("dayExplorerQuery")
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .onSubmit {find()}
                Button("Find recorded days"){find()}.disabled(term.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty)
                Text("Match a saved place name or a recorded segment’s estimated activity, such as Walking. No address lookup.").font(.footnote)
            }
            Section("Observed on this day") {
                if let s=summary {
                    let w=ObservedDay.range(day),elapsed=max(0,min(Date(),w.end).timeIntervalSince(w.start))
                    LabeledContent("Samples",value:"\(s.samples)")
                    LabeledContent("Distance",value:distanceText(s.meters,units:log.units))
                    LabeledContent("Connected",value:elapsedText(s.seconds))
                    LabeledContent("Unknown",value:elapsedText(max(0,elapsed-s.seconds)))
                    LabeledContent("Breaks between samples",value:"\(s.breaks)")
                    ForEach(s.activities.keys.sorted(),id:\.self){ name in
                        LabeledContent("Estimated "+name,value:"\(s.activities[name] ?? 0) segments")
                    }
                    Button("View day on map"){log.load(w);closeMapOverlay()}
                } else if error {Text("Could not read local history.")} else {ProgressView("Reading one day…")}
            }
            if let s=summary {
                Section("Recorded visits") {
                    let places=s.visits.filter{$0.episodes>0}
                    if places.isEmpty {Text("No visible saved places visited.")}
                    ForEach(places){ visit in
                        LabeledContent(visit.place.name,value:"\(visit.episodes) visits · "+elapsedText(visit.seconds))
                    }
                    Text("Count time only between connected samples inside the same saved radius. A lone sample adds no time. Private zones and gaps are excluded. Visits are split at local midnight. Overlapping places may each count the same time.").font(.footnote)
                }
            }
        }
        .navigationTitle("Day explorer")
        .task(id:day) {
            summary=nil;error=false
            do {
                let safe=try log.exportPlaces() // Fail closed if the device-local Home settings are unavailable.
                let r=try await log.database.readDay(ObservedDay.range(day),places:safe)
                try Task.checkCancellation();summary=r
            } catch {if !Task.isCancelled {self.error=true}}
        }
        .sheet(item:$search){ q in
            NavigationStack { DayMatches(query:q.term,places:q.places,store:log.database) { result in
                day=result;search=nil
            }.toolbar { Button("Done"){search=nil}.accessibilityIdentifier("dayExplorerResultsDone") } }
        }
    }
    private func find() {
        let t=term.trimmingCharacters(in:.whitespacesAndNewlines)
        guard !t.isEmpty else {return}
        do {search=DayQuery(term:t,places:try log.exportPlaces())}
        catch {summary=nil;self.error=true;log.problem="Home privacy settings are unavailable. Reopen Waylog."}
    }
}
private struct DayQuery:Identifiable {let id=UUID();let term:String;let places:[Place]}
private struct DayMatches:View {
    let query:String,places:[Place],store:RouteLog,choose:(Date)->Void
    @State private var before=Date.distantFuture
    @State private var dates=[Date]()
    @State private var message=""
    @State private var more:Date?
    @State private var loading=true
    var body:some View {
        List {
            Section(query) {
                if loading {ProgressView("Checking recorded days…")}
                else {
                    Text(message).accessibilityIdentifier("dayExplorerResultStatus")
                    ForEach(dates,id:\.self){ d in Button(d.formatted(date:.complete,time:.omitted)){choose(d)} }
                    if let more {Button("Search older recorded days"){before=more}}
                }
            }
        }.navigationTitle("Matching days")
         .task(id:before) {
            loading=true;dates=[];more=nil
            do {
                var cursor=before,seen=0,found=[Date]()
                for _ in 0..<14 {
                    try Task.checkCancellation()
                    guard let at=try await store.recordedDate(before:cursor) else {break}
                    let w=ObservedDay.range(at),s=try await store.readDay(w,places:places)
                    if s.matches(query){found.append(w.start)};seen+=1;cursor=w.start
                }
                let next = try await store.recordedDate(before:cursor)
                try Task.checkCancellation()
                dates=found;more=next==nil ? nil : cursor
                message="\(found.count) matching days out of \(seen) recorded days checked."
                loading=false
            } catch {
                if !Task.isCancelled {message="Could not read local history.";loading=false}
            }
        }
    }
}
