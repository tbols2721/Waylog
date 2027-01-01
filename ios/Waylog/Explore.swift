import MapKit
import SwiftUI
import Charts

struct Event:Identifiable {
    var name:String
    var year:Int
    var point:Point
    var id:String { name+point.label }
}
struct Atlas {
    var year=0
    var lines=[Line]()
    var highlight: Event?
    static func rows(_ name:String)->[[Any]] {
        guard let url=Bundle.main.url(forResource:name,withExtension:"js",subdirectory:"data"),
              let text=try? String(contentsOf:url,encoding:.utf8) else {return []}
        return text.split(separator:"\n").compactMap { line in
            guard line.first=="[" else {return nil}
            return (try? JSONSerialization.jsonObject(with:Data(line.dropLast().utf8))) as? [Any]
        }
    }
    static func borders(_ year:Int)->Atlas {
        var atlas=Atlas(year:year)
        if year==0 {return atlas}
        for row in rows("world\(year)") {
            for case let data as [Double] in row.dropFirst() where data.count>=6 {
                var coords=[CLLocationCoordinate2D]()
                for i in stride(from:0,to:data.count-1,by:2) {
                    let point=CLLocationCoordinate2D(latitude:data[i+1],longitude:data[i])
                    if let last=coords.last,abs(point.longitude-last.longitude)>180 {
                        if coords.count>1 {atlas.lines.append(.init(id:atlas.lines.count,coords:coords))}
                        coords=[]
                    }
                    coords.append(point)
                }
                if coords.count>1 {atlas.lines.append(.init(id:atlas.lines.count,coords:coords))}
            }
        }
        return atlas
    }
    static func events(near p:Point?)->[Event] {
        var list=[Event]()
        for r in rows("historyEvents") {
            guard r.count==4,let y=r[0] as? Int,let lat=r[1] as? Double,let lon=r[2] as? Double,let label=r[3] as? String else {continue}
            list.append(.init(name:"\(y) · \(label)",year:y,point:.init(sessionId:0,timestampMs:0,latitude:lat,longitude:lon)))
        }
        if let p {list.sort{$0.point.distance(p)<$1.point.distance(p)}}
        return list
    }
}
struct ExploreView:View {
    @EnvironmentObject var log:Recorder
    @Environment(\.dismiss) var done
    @Binding var history:Atlas
    @Binding var gateStart:Point?
    @Binding var focus:Point?
    @Binding var tilt:Bool
    @AppStorage("fog") var fog=false
    @AppStorage("neon") var neon=false
    @AppStorage("imagery") var imagery=false
    @State var info=Analysis()
    @State var events=[Event]()
    @State var loading=true
    @State var loadingMap=false
    @State var label=""
    @State private var resetUnreadable=false
    var reference:Point? {log.selected ?? log.points.last}
    var segment:[Point] {
        guard let p=reference else {return []}
        return info.segments.first(where:{$0.contains(where:{$0.id==p.id})}) ?? []
    }
    var body:some View {
        NavigationStack {
            List {
                Section { NavigationLink("Help & guide"){HelpGuideView(query:"Maps & exploration")} }
                Section {
                    Toggle("Fog of War",isOn:$fog)
                    Toggle("’80s mode",isOn:$neon)
                    Toggle("Satellite imagery",isOn:$imagery)
                    NavigationLink("Historical maps & events"){historical}
                    NavigationLink("Home"){HomeView(reference:reference,latest:log.latest)}
                }
                if loading {ProgressView("Studying the selected period…")}
                Section("Movement intelligence") {
                    NavigationLink("Day explorer"){DayExplorerView(closeMapOverlay:{done()})}
                    NavigationLink("Travel patterns"){movement}
                    NavigationLink("Exploration atlas"){atlas}
                    NavigationLink("Trips · \(info.trips.count)"){trips}
                    if let p=info.parking {
                        Button("Likely parked · \(p.date.formatted())"){guide(.park,[p])}
                    } else {Text("No likely parking stop in this period.").foregroundStyle(.secondary)}
                    Button("Race a ghost"){guide(.ghost,segment)}.disabled(segment.count<2)
                    Button("Retrace breadcrumbs"){guide(.back,Array(segment.reversed()))}.disabled(segment.count<2)
                    Text("Pick a point on the reference segment. Start tracking near its beginning for ghost mode, or at its end to retrace. Bearings are straight lines and do not account for obstacles.").font(.footnote)
                }
                Section("GPS & environment") {
                    NavigationLink("Offline reference route"){ReferenceScreen(segment:segment)}
                    Button("3D terrain replay"){tilt=true;focus=reference;done()}.disabled(reference==nil)
                    Text("Use the play button on the tilted map. Apple Maps terrain varies by area.").font(.footnote)
                    NavigationLink("Elevation profile"){profile}
                    if let p=reference {
                        LabeledContent("GPS accuracy",value:p.accuracyMeters.map{distanceText($0,units:log.units)} ?? "Unknown")
                        NavigationLink("Weather at this point"){WeatherView(point:p)}
                    }
                    NavigationLink("Steps & Health"){HealthView()}
                    NavigationLink("Checkpoints & places"){rules}
                }
            }.navigationTitle("Explore").toolbar{Button("Done"){done()}}
                .task(id:log.generationShown) {
                    loading=true
                    let rows=log.points,places=log.allPlaces,p=reference
                    let report=await Task.detached {Analysis(rows,places:places)}.value
                    info=report;events=await Task.detached {Atlas.events(near:p)}.value;loading=false
                }
        }
    }
    private func guide(_ mode:Direction.Mode,_ points:[Point]) {
        guard let first=points.first else {return}
        log.guide=Direction(mode:mode,path:points,marker:first)
        if let live=log.latest {log.guide?.update(live,units:log.units)}
        focus=first;done()
    }
    var movement:some View {
        List {
            Section("Time by estimated mode") {
                ForEach(info.modes.keys.sorted(),id:\.self){k in LabeledContent(k,value:elapsedText(info.modes[k] ?? 0))}
            }
            Section("Time at saved places") {
                ForEach(info.visits.keys.sorted(),id:\.self){k in LabeledContent(k,value:elapsedText(info.visits[k] ?? 0))}
            }
            Section("Recurring trips · tap for fastest") {
                ForEach(info.patterns.filter{$0.trips.count>1}) {pattern in
                    Button {show(pattern.best)} label:{
                        VStack(alignment:.leading) {
                            Text(pattern.best.first.label+" → "+pattern.best.last.label)
                            Text(pattern.detail).font(.footnote)
                        }
                    }
                }
            }
            Section("Repeated delays") {
                ForEach(info.delays){entry in
                    Button("\(entry.count) visits · \(elapsedText(entry.seconds)) · \(entry.point.label)") {focus=entry.point;done()}
                }
                Text("Nearby slowdowns between driving stretches. Traffic lights and GPS errors can affect these estimates.").font(.footnote)
            }
        }.navigationTitle("Travel patterns")
    }
    var atlas:some View {
        List {
            Text("\(info.discoveries.count) areas · \(distanceText(info.distance,units:log.units))")
            ForEach([25,500,5000],id:\.self){n in ProgressView("\(n) areas",value:Double(min(n,info.discoveries.count)),total:Double(n))}
            Section("Latest first visits · selected period") {
                ForEach(Array(info.discoveries.values.sorted{$0.date>$1.date}.prefix(100))){p in
                    Button(p.date.formatted()+" · "+p.label){focus=p;log.selected=p;done()}
                }
                Text("Approximately 110 m per area. The local desktop viewer can also show cities, regions and countries.").font(.footnote)
            }
        }.navigationTitle("Exploration atlas")
    }
    func show(_ t:Trip){
        log.load(.init(start:t.first.date,end:t.last.date.addingTimeInterval(0.001),title:"Trip"));done()
    }
    var trips:some View {
        List(info.trips.reversed()){trip in
            VStack(alignment:.leading) {
                Button {show(trip)} label:{
                    VStack(alignment:.leading){Text(trip.first.date.formatted());Text(distanceText(trip.distance,units:log.units)+" · "+elapsedText(trip.duration)).font(.subheadline)}
                }.buttonStyle(.plain)
                NavigationLink("Delete trip GPS points…"){HistoryDeletionView(trip:trip)}.disabled(log.recording)
            }
        }.navigationTitle("Continuous trips")
    }
    var profile:some View {
        let data=Array(segment.filter{$0.altitudeMeters != nil})
        return List {
            if data.isEmpty {Text("No altitude available for this segment.")}
            else {
                Chart(data) {p in LineMark(x:.value("Time",p.date),y:.value("Height ("+log.units.smallLabel+")",log.units.heightValue(p.altitudeMeters ?? 0)))}
                    .chartYScale(domain:.automatic(includesZero:false)).frame(height:220)
                LabeledContent("Segment low",value:distanceTextHeight(data.compactMap(\.altitudeMeters).min()))
                LabeledContent("Segment high",value:distanceTextHeight(data.compactMap(\.altitudeMeters).max()))
            }
            LabeledContent("Period climb",value:log.units.height(info.gain))
            LabeledContent("Period descent",value:log.units.height(info.loss))
            Text("GPS heights are approximate. Total climb and descent use changes of 3 m or more.").font(.footnote)
        }.navigationTitle("Elevation")
    }
    func distanceTextHeight(_ h:Double?)->String {log.units.height(h)}
    var historical:some View {
        List {
            Section("Approximate world borders") {
                if loadingMap {ProgressView()}
                ForEach([0,1800,1900,1914,1945,1960,2000],id:\.self) {y in
                    Button(y==0 ? "Clear overlay":String(y)){
                        loadingMap=true
                        Task {history=await Task.detached{Atlas.borders(y)}.value;loadingMap=false;done()}
                    }.disabled(loadingMap)
                }
                Text("Historical Basemaps © A. Ourednik and contributors · GPL-3.0. USGS ComCat and selected events.").font(.footnote)
            }
            Section("Events near the selected point") {
                ForEach(events) {event in Button(event.name){history.highlight=event;focus=event.point;done()}}
            }
        }.navigationTitle("Historical maps")
    }
    var rules:some View {
        Form {
            Section("Home") {
                NavigationLink("Home") {HomeView(reference:reference,latest:log.latest)}
                Text(log.home==nil ? "Set a private home location." : "Home saved on this device.").font(.footnote)
            }
            if log.placesUnavailable {
                Section("Saved places unavailable") {
                    Text("Recording, GPS exports and weather requests are paused. Reopen Waylog to retry. Reset only if you are ready to recreate these zones.")
                    Button("Reset unreadable saved places",role:.destructive){resetUnreadable=true}
                }
            }
            Section("Use a selected or latest point") {
                TextField("Name",text:$label)
                if let p=reference {
                    Text(p.label)
                    Button("Save this place"){
                        var copy=p;copy.localSteps=nil
                        log.places.append(Place(name:label.isEmpty ? "Place":label,point:copy,radius:100,privacy:0,reminder:0));label=""
                    }.disabled(log.placesUnavailable)
                    if let start=gateStart {
                        Button("Finish checkpoint line") {
                            log.gates.append(Gate(name:label.isEmpty ? "Checkpoint":label,a:start,b:p))
                            gateStart=nil;log.alerts();label=""
                        }.disabled(start.distance(p)<5 || start.distance(p)>10000)
                        Button("Cancel line"){gateStart=nil}
                    } else {Button("Start checkpoint line"){gateStart=p;done()}}
                }
                Text("For a line, select its first point, then select another point 5 m to 10 km away on the map. Reminders use saved GPS fixes while recording.").font(.footnote)
            }
            ForEach($log.places){$site in
                Section(site.name) {
                    Stepper("Radius "+log.units.height(site.radius),value:$site.radius,in:25...5000,step:25)
                    Picker("Privacy",selection:$site.privacy){Text("Normal").tag(0);Text("Hide on export").tag(1);Text("Do not record").tag(2)}
                    if site.privacy != 2 {
                        Picker("Reminder",selection:$site.reminder){Text("Off").tag(0);Text("Arrival").tag(1);Text("Departure").tag(2);Text("Both").tag(3)}
                            .onChange(of:site.reminder){_,n in if n>0 {log.alerts()}}
                    }
                    Button("Remove place",role:.destructive){let id=site.id;log.places.removeAll{$0.id==id}}
                }
            }
            Section("Checkpoints · swipe to delete") {
                ForEach(log.gates){g in Text(g.name)}.onDelete{log.gates.remove(atOffsets:$0)}
            }
        }.navigationTitle("Places & lines")
        .confirmationDialog("Discard saved places and their privacy restrictions?",isPresented:$resetUnreadable,titleVisibility:.visible) {
            Button("Discard unreadable places",role:.destructive){log.resetUnreadablePlaces()}
            Button("Cancel",role:.cancel){}
        } message:{Text("Home, checkpoints and GPS history stay unchanged. Recreate other private zones before recording or exporting.")}
    }
}

struct HomeView:View {
    @EnvironmentObject var log:Recorder
    @Environment(\.dismiss) private var done
    let reference:Point?
    let latest:Point?
    @State private var address=""
    @State private var latitude=""
    @State private var longitude=""
    @State private var radius=100.0
    @State private var privacy=1
    @State private var initialized=false
    @State private var removing=false
    @State private var homeError=""
    private var value:HomePlace? {
        guard let lat=Double(latitude.trimmingCharacters(in:.whitespacesAndNewlines)),
              let lon=Double(longitude.trimmingCharacters(in:.whitespacesAndNewlines)) else {return nil}
        let entry=HomePlace(address:address.trimmingCharacters(in:.whitespacesAndNewlines),
                            latitude:lat,longitude:lon,radius:radius,privacy:privacy)
        return entry.valid ? entry : nil
    }
    private func use(_ point:Point) {
        latitude=String(point.latitude);longitude=String(point.longitude)
    }
    var body:some View {
        Form {
            Section("Address · local to this device") {
                TextField("Street address (optional)",text:$address)
                    .autocorrectionDisabled().accessibilityIdentifier("homeAddress")
                Text("No online address lookup. Home details are excluded from exports and backups.").font(.footnote)
            }
            Section("Location") {
                TextField("Latitude",text:$latitude).keyboardType(.numbersAndPunctuation).accessibilityIdentifier("homeLatitude")
                TextField("Longitude",text:$longitude).keyboardType(.numbersAndPunctuation).accessibilityIdentifier("homeLongitude")
                if let reference {Button("Use selected route point"){use(reference)}}
                if let latest {Button("Use current GPS fix"){use(latest)}}
                Text("Enter coordinates or choose a recorded point.").font(.footnote)
            }
            Section("Privacy zone") {
                Stepper("Radius "+log.units.height(radius),value:$radius,in:25...5000,step:25)
                Picker("Privacy",selection:$privacy) {
                    Text("Normal").tag(0)
                    Text("Hide on export").tag(1)
                    Text("Do not record").tag(2)
                }
                Text("Home details always stay local. Hide on export omits GPS points inside the radius. Do not record also pauses recording inside it. Nearby points may reveal the area.").font(.footnote)
            }
            Button("Save Home") {
                guard let value else {return}
                do {try log.setHome(value);done()} catch {homeError="Unable to save Home."}
            }.disabled(value==nil)
            if log.home != nil || log.homeUnavailable {
                Button("Remove Home",role:.destructive){removing=true}
            }
            if !homeError.isEmpty {Text(homeError).foregroundStyle(.red)}
        }
        .navigationTitle("Home")
        .scrollDismissesKeyboard(.interactively)
        .onAppear {
            guard !initialized else {return}
            initialized=true
            if let existing=log.home {
                address=existing.address;latitude=String(existing.latitude);longitude=String(existing.longitude)
                radius=existing.radius;privacy=existing.privacy
            }
        }
        .confirmationDialog("Remove Home and its export restrictions?",isPresented:$removing,titleVisibility:.visible) {
            Button("Remove Home",role:.destructive) {
                do {try log.setHome(nil);done()} catch {homeError="Unable to remove Home."}
            }
        }
    }
}
