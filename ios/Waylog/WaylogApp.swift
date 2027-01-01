import SwiftUI
import UIKit
import MapKit
import UniformTypeIdentifiers
import CoreMotion
import Charts

enum Appearance: String, CaseIterable, Hashable {
    case system, light, dark, flightDeck = "flightDeck"
    var title: String { self == .flightDeck ? "Flight Deck" : rawValue.capitalized }
    func scheme(neon: Bool) -> ColorScheme? {
        if neon { return .dark }
        switch self { case .system: return nil; case .light: return .light; case .dark, .flightDeck: return .dark }
    }
}

// Original Flight Deck display palette shared with the Android values.
// MapKit retains its own native dark cartography and labels; no overlay tint on imagery.
enum FlightDeckPalette {
    static func active(_ appearance: Appearance, neon: Bool) -> Bool { appearance == .flightDeck && !neon }
    static let ink = Color(red:236.0/255.0, green:246.0/255.0, blue:232.0/255.0)
    static let accent = Color(red:169.0/255.0, green:244.0/255.0, blue:124.0/255.0)
    static let muted = Color(red:181.0/255.0, green:201.0/255.0, blue:173.0/255.0)
    static let surface = Color(red:21.0/255.0, green:27.0/255.0, blue:22.0/255.0)
    static let background = Color(red:12.0/255.0, green:17.0/255.0, blue:14.0/255.0)
    static let statusGreen = Color(red:123.0/255.0, green:224.0/255.0, blue:191.0/255.0)
    static let red = Color(red:255.0/255.0, green:156.0/255.0, blue:155.0/255.0)
}

// Apply appearance at the native window so all sheets and system controls
// inherit it. Setting .unspecified really removes the app override instead
// of leaving a prior explicit SwiftUI color-scheme preference in the window.
private struct WindowAppearance: UIViewRepresentable {
    let scheme: ColorScheme?

    final class Anchor: UIView {
        var style: UIUserInterfaceStyle = .unspecified
        func apply() {
            if let window, window.overrideUserInterfaceStyle != style {
                window.overrideUserInterfaceStyle = style
            }
        }
        override func didMoveToWindow() {
            super.didMoveToWindow()
            apply()
        }
    }

    func makeUIView(context: Context) -> Anchor { Anchor() }
    func updateUIView(_ view: Anchor, context: Context) {
        view.style = scheme == .dark ? .dark : scheme == .light ? .light : .unspecified
        view.apply()
    }
}

@main
struct WaylogApp: App {
    @StateObject private var log=Recorder()
    @AppStorage("appearance") private var appearance=Appearance.system
    @AppStorage("neon") private var neon=false
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            RouteView().environmentObject(log)
                .tint(FlightDeckPalette.active(appearance,neon:neon) ? FlightDeckPalette.accent : nil)
                .background(WindowAppearance(scheme:appearance.scheme(neon:neon))
                    .frame(width:0,height:0).allowsHitTesting(false).accessibilityHidden(true))
                .onChange(of:phase) { _,next in
                    if next == .active {
                        if log.range.title=="Today" && log.range != Period.recent() { log.load(.recent()) }
                        Task {await log.syncIfDue()}
                    }
                }
        }
    }
}
struct JSONFile: FileDocument {
    static var readableContentTypes:[UTType] { [.json] }
    let data:Data
    init(data:Data){self.data=data}
    init(configuration: ReadConfiguration) throws {
        guard let data=configuration.file.regularFileContents else {throw LogError.invalid}
        self.data=data
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {FileWrapper(regularFileWithContents:data)}
}

enum Panel:String,Identifiable {
    case range,explore,settings
    var id:String {rawValue}
}
struct Line:Identifiable {
    var id:Int
    var coords:[CLLocationCoordinate2D]
}
struct RouteView:View {
    @EnvironmentObject var log:Recorder
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @AppStorage("appearance") private var appearance=Appearance.system
    @AppStorage("fog") var fog=false
    @AppStorage("neon") var neon=false
    @AppStorage("imagery") var imagery=false
    @State var panel:Panel?
    @State var camera=MapCameraPosition.automatic
    @State var frame=MKCoordinateRegion()
    @State var file:JSONFile?
    @State var saving=false
    @State var opening=false
    @State var exportOptions=false
    @State var working=false
    @State var index=0.0
    @State var playback=false
    @State var lines=[Line]()
    @State var history=Atlas()
    @State var gateStart:Point?
    @State var focus:Point?
    @State var tilt=false
    var flightDeck:Bool {FlightDeckPalette.active(appearance,neon:neon)}
    var ink:Color {flightDeck ? FlightDeckPalette.accent : neon ? .cyan : colorScheme == .dark ? Color(red:0.46,green:0.72,blue:1) : .blue}
    var body:some View {
        NavigationStack {
            Group {
                if dynamicTypeSize.isAccessibilitySize {
                    ScrollViewReader { scroll in
                        ScrollView {
                            VStack(spacing:0) {
                                header.padding(.horizontal).padding(.vertical,6).id("routeTop")
                                routeControls
                                Button("Tracking controls") { scroll.scrollTo("routeActions",anchor:.bottom) }
                                    .buttonStyle(.bordered).padding()
                                Divider()
                                map.frame(height:340)
                                Divider()
                                footer
                                Button("Map and navigation") { scroll.scrollTo("routeTop",anchor:.top) }
                                    .buttonStyle(.bordered).padding().id("routeActions")
                            }
                        }
                    }
                } else {
                    VStack(spacing:0) {
                        header.padding(.horizontal).padding(.vertical,6)
                        routeControls
                        Divider()
                        map
                        Divider()
                        footer
                    }
                }
            }
            .background(flightDeck ? FlightDeckPalette.surface : Color.clear)
            .toolbar(.hidden,for:.navigationBar)
            .sheet(item:$panel) { value in
                switch value {
                case .range: PeriodView()
                case .explore: ExploreView(history:$history,gateStart:$gateStart,focus:$focus,tilt:$tilt)
                case .settings: SettingsView()
                }
            }
            .confirmationDialog("Route data",isPresented:$exportOptions) {
                Button("Export selected period"){save(log.range)}
                Button("Export all history"){save(.all)}
                Button("Import Waylog JSON"){opening=true}.disabled(log.recording)
            } message: {Text("Exports omit private zones, step counts and Health data. Other coordinates are precise.")}
            .fileExporter(isPresented:$saving,document:file,contentType:.json,defaultFilename:"Waylog"){ result in
                file=nil;if case .failure = result {log.problem="Export could not be saved."}
            }
            .fileImporter(isPresented:$opening,allowedContentTypes:[.json]){result in
                guard let url=try? result.get() else {return}
                Task {
                    working=true;defer{working=false}
                    do {
                        try await Task.detached { [store=log.database] in
                            let access=url.startAccessingSecurityScopedResource()
                            defer {if access {url.stopAccessingSecurityScopedResource()}}
                            let data=try RouteFile.open(url)
                            try await store.append(data)
                        }.value
                        log.load(.all)
                    } catch {log.problem="Choose a valid Waylog JSON export (up to 32 MiB and 100,000 points)."}
                }
            }
            .alert("Waylog",isPresented:Binding(get:{log.problem != nil},set:{if !$0 {log.problem=nil}})) {
                Button("OK"){log.problem=nil}
            } message: {Text(log.problem ?? "")}
        }
        .tint(ink)
        .onChange(of:log.points.last?.id){_,_ in refresh()}
        .onChange(of:log.range){_,_ in playback=false;index=0;log.follow=true}
        .onChange(of:log.generationShown,initial:true){_,_ in refresh()}
        .onChange(of:log.selected?.id){_,id in
            if let id,log.points.indices.contains(Int(index)),log.points[Int(index)].id != id,
               let i=log.points.firstIndex(where:{$0.id==id}) {index=Double(i)}
        }
        .onChange(of:focus){_,p in if let p {move(p);focus=nil}}
        .onChange(of:history.year){_,year in if year>0 {
            camera = .region(.init(center:log.selected?.coordinate ?? log.points.last?.coordinate ?? .init(latitude:30,longitude:0),latitudinalMeters:4000000,longitudinalMeters:4000000))
        }}
        .onChange(of:tilt){_,_ in if let p=log.selected ?? log.points.last {move(p)}}
        .task(id:playback){
            while playback && !Task.isCancelled && Int(index)+1<log.points.count {
                let i=Int(index),next=log.points[i+1]
                let delay=next.joins(log.points[i]) ? max(0.05,next.date.timeIntervalSince(log.points[i].date)/30) : 0.25
                do {try await Task.sleep(nanoseconds:UInt64(delay*1e9))} catch {return}
                if !Task.isCancelled && playback && log.points.indices.contains(i+1) {select(i+1);if tilt {move(next)}}
            }
            if !Task.isCancelled {playback=false}
        }
    }
    private var routeTitle:some View {
        Label(neon ? "WAYLOG ’85" : "Waylog",systemImage:"point.topleft.down.to.point.bottomright.curvepath")
            .font(.system(.title,design:flightDeck ? .monospaced : .default).bold())
            .foregroundStyle(flightDeck ? FlightDeckPalette.accent : neon ? Color.pink:Color.primary)
            .accessibilityIdentifier("waylogTitle")
            .accessibilityValue(flightDeck ? "Flight Deck" : colorScheme == .dark ? "Dark":"Light")
    }
    private var routeStatus:some View {
        Text(log.status).font(.caption.bold()).foregroundStyle(log.recording ? (flightDeck ? FlightDeckPalette.statusGreen : Color.green) : (flightDeck ? FlightDeckPalette.muted : Color.secondary))
    }
    private var settingsButton:some View {
        Button {panel = .settings} label:{Image(systemName:"gearshape").padding(8)}.accessibilityLabel("Settings")
    }
    @ViewBuilder private var header:some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment:.leading,spacing:6) {
                routeTitle
                HStack {routeStatus; Spacer(); settingsButton}
            }
        } else {
            HStack {routeTitle; Spacer(); routeStatus; settingsButton}
        }
    }
    private var routeControls:some View {
        let layout = dynamicTypeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing:8)) : AnyLayout(HStackLayout(spacing:12))
        return layout {
            Button {panel = .range} label:{
                Label(log.range.title,systemImage:"calendar")
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                    .minimumScaleFactor(dynamicTypeSize.isAccessibilitySize ? 1 : 0.75)
                    .fixedSize(horizontal:false,vertical:true)
            }
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength:0) }
            Button {panel = .explore} label:{Label("Explore",systemImage:"safari").fixedSize(horizontal:false,vertical:true)}
            Button {log.follow=true;if let p=log.points.last {move(p)}} label:{
                Image(systemName:"location.fill").frame(minWidth:22)
            }.accessibilityLabel("Follow latest point").disabled(log.points.isEmpty)
        }.font(.subheadline.bold()).buttonStyle(.bordered).buttonBorderShape(.capsule)
            .padding(.horizontal).padding(.bottom,10)
    }
    var map:some View {
        MapReader { proxy in
            Map(position:$camera) {
                ForEach(history.lines){line in MapPolyline(coordinates:line.coords).stroke(.orange,lineWidth:1.5)}
                ForEach(lines) {line in
                    MapPolyline(coordinates:line.coords).stroke(flightDeck ? FlightDeckPalette.background : neon ? Color.pink : colorScheme == .dark ? Color.black : Color.white,lineWidth:8)
                    MapPolyline(coordinates:line.coords).stroke(ink,lineWidth:4)
                }
                ForEach(log.gates){g in MapPolyline(coordinates:[g.a.coordinate,g.b.coordinate]).stroke(.orange,lineWidth:4)}
                if log.points.count>1,let p=log.points.first {
                    Annotation("Start",coordinate:p.coordinate) {
                        Circle().fill(Color.green).overlay(Circle().stroke(.white,lineWidth:2))
                            .frame(width:14,height:14).allowsHitTesting(false)
                    }
                }
                if let p=log.points.last {Marker("Last",systemImage:"location.fill",coordinate:p.coordinate).tint(ink)}
                if let p=log.selected {
                    Annotation("",coordinate:p.coordinate) {
                        Text(p.date,style:.time).font(.caption.bold()).padding(7).foregroundStyle(.white).background(.black,in:Capsule())
                    }
                }
                if let p=log.guide?.marker {Marker("Target",coordinate:p.coordinate).tint(.pink)}
                if let p=gateStart {Marker("Line start",coordinate:p.coordinate).tint(.orange)}
                if let p=history.highlight {Marker(p.name,coordinate:p.point.coordinate).tint(.brown)}
            }
            .mapStyle(imagery ? .hybrid(elevation:.realistic) : .standard(elevation:.realistic,emphasis:.muted))
            .mapControls {MapCompass();MapScaleView().environment(\.locale,Locale(identifier:log.units == .metric ? "en_GB" : "en_US"))}
            .onMapCameraChange(frequency:.continuous){event in
                if fog {frame=event.region}
                if log.follow && camera.positionedByUser {log.follow=false}
            }
            .overlay {
                if fog && !log.points.isEmpty {
                    Canvas { ctx,size in
                        _=frame.span.latitudeDelta
                        ctx.fill(Path(CGRect(origin:.zero,size:size)),with:.color(Color.indigo.opacity(0.83)))
                        ctx.blendMode = .destinationOut
                        for line in lines {
                            var path=Path()
                            for (i,c) in line.coords.enumerated() {
                                if let xy=proxy.convert(c,to:.local) {
                                    if i==0 {path.move(to:xy);ctx.fill(Path(ellipseIn:CGRect(x:xy.x-36,y:xy.y-36,width:72,height:72)),with:.color(.black))}
                                    else {path.addLine(to:xy)}
                                }
                            }
                            ctx.stroke(path,with:.color(.black),style:.init(lineWidth:72,lineCap:.round,lineJoin:.round))
                        }
                    }.compositingGroup().allowsHitTesting(false).padding(.bottom,30)
                }
            }
            .onTapGesture(coordinateSpace:.local){xy in
                playback=false
                if let c=proxy.convert(xy,from:.local) {
                    if let i=log.points.nearest(to:c) {select(i)}
                }
            }
            .overlay(alignment:.topLeading) {
                if history.year>0 {
                    Text("\(String(history.year)) · A. Ourednik").font(.caption2).padding(5)
                        .background(.regularMaterial,in:Capsule()).padding(10).allowsHitTesting(false)
                }
            }
        }
    }
    var footer:some View {
        VStack(spacing:10) {
            if let guide=log.guide {Button(guide.message+" · End"){log.guide=nil}.font(.footnote.bold())}
            if let p=log.selected {
                HStack {
                    Button {select(max(0,Int(index)-1))} label:{Image(systemName:"chevron.left")}
                    Spacer()
                    VStack {
                        Text(p.date.formatted(date:.abbreviated,time:.standard)).bold()
                        Text(p.label+"  ·  "+(log.units.height(p.altitudeMeters))).font(.caption)
                    }
                    Spacer()
                    Button {select(min(log.points.count-1,Int(index)+1))} label:{Image(systemName:"chevron.right")}
                    Button {playback=false;log.selected=nil} label:{Image(systemName:"xmark.circle.fill")}
                }
            } else if log.points.isEmpty {
                Text(log.recording ? "Waiting for GPS" : "Ready to track").font(.headline)
                Text("Precise location · \(log.interval) s target").font(.footnote).foregroundStyle(.secondary).fixedSize(horizontal:false,vertical:true)
            } else {
                let layout = dynamicTypeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing:8)) : AnyLayout(HStackLayout())
                layout {
                    metric(distanceText(log.stats.distance,units:log.units),"Distance")
                    Divider();metric(elapsedText(log.stats.seconds),"Tracked time")
                    Divider();metric(log.stats.stepSamples>0 ? "\(log.stats.steps)" : "\(log.points.count)",log.stats.stepSamples>0 ? "Steps":"GPS points")
                }.frame(height:dynamicTypeSize.isAccessibilitySize ? nil : 43)
            }
            if log.points.count>1 {
                let layout = dynamicTypeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing:8)) : AnyLayout(HStackLayout())
                layout {
                    Button {
                        if playback {playback=false}
                        else {if Int(index)>=log.points.count-1 || log.selected==nil {select(0)};playback=true}
                    } label:{Image(systemName:playback ? "pause.fill":"play.fill")}.accessibilityLabel("Replay")
                    Slider(value:Binding(get:{min(index,Double(log.points.count-1))},set:{playback=false;select(Int($0))}),in:0...Double(max(1,log.points.count-1)),step:1)
                    Text("30×").font(.caption.bold())
                    Button(tilt ? "2D":"3D"){tilt.toggle()}.bold()
                }.frame(height:dynamicTypeSize.isAccessibilitySize ? nil : 26)
            }
            let actions = dynamicTypeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing:8)) : AnyLayout(HStackLayout())
            actions {
                Button {playback=false;if log.recording {log.stop()} else {log.start()}} label:{
                    Label(log.recording ? "Stop tracking":"Start tracking",systemImage:log.recording ? "stop.circle":"record.circle").fixedSize(horizontal:false,vertical:true).frame(maxWidth:.infinity)
                        .foregroundStyle(colorScheme == .dark ? Color.black : Color.white)
                }.buttonStyle(.borderedProminent).tint(log.recording ? (flightDeck ? FlightDeckPalette.red : .red):ink)
                Button {exportOptions=true} label:{Label("Data",systemImage:"square.and.arrow.up").fixedSize(horizontal:false,vertical:true)}.buttonStyle(.bordered).disabled(working)
            }.controlSize(.large).fontWeight(.semibold)
        }.padding(.horizontal).padding(.vertical,12)
    }
    func metric(_ value:String,_ title:String)->some View {
        VStack(spacing:3){Text(value).font(.headline).lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1).minimumScaleFactor(dynamicTypeSize.isAccessibilitySize ? 1 : 0.6).fixedSize(horizontal:false,vertical:true).accessibilityIdentifier("waylogMetric-"+title);Text(title).font(.caption).foregroundStyle(.secondary)}.frame(maxWidth:.infinity)
    }
    func select(_ i:Int){guard log.points.indices.contains(i) else {return};index=Double(i);log.selected=log.points[i];log.follow=false}
    func move(_ p:Point) {
        camera = .camera(MapCamera(centerCoordinate:p.coordinate,distance:tilt ? 760:1150,heading:tilt ? p.bearingDegrees ?? 0:0,pitch:tilt ? 65:0))
    }
    func refresh(){
        lines=log.stats.segments.enumerated().map { i,segment in
            let step=max(1,segment.count/8000)
            var coords=stride(from:0,to:segment.count,by:step).map{segment[$0].coordinate}
            if step>1,let last=segment.last {coords.append(last.coordinate)}
            return Line(id:i,coords:coords)
        }
        if log.follow,let p=log.points.last {
            if log.recording || log.points.count==1 {move(p)} else {camera = .automatic}
        }
    }
    func save(_ period:Period) {
        working=true
        Task {
            defer{working=false}
            do {file=JSONFile(data:try await log.database.export(period,places:try log.exportPlaces()));saving=true}
            catch {log.problem="Unable to prepare the export."}
        }
    }
}

struct PeriodView:View {
    @EnvironmentObject var log:Recorder
    @Environment(\.dismiss) var done
    @State private var from=Calendar.current.startOfDay(for:Date())
    @State private var until=Date()
    var body:some View {
        NavigationStack {
            Form {
                ForEach([1,7,30],id:\.self){d in Button(Period.recent(d).title){log.load(.recent(d));done()}}
                Button("All time"){log.load(.all);done()}
                Section("Custom period") {
                    DatePicker("From",selection:$from)
                    DatePicker("Through",selection:$until)
                    Button("Show route"){log.load(.init(start:from,end:until.addingTimeInterval(1),title:"Custom"));done()}.disabled(from>until)
                }
            }.navigationTitle("Time period").toolbar{Button("Close"){done()}}
        }
    }
}
