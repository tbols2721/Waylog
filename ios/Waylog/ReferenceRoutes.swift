import Foundation
import SwiftUI
import UniformTypeIdentifiers
import UserNotifications
import simd

struct RoutePosition: Codable, Equatable {
    let lat,lon:Double
    var valid:Bool {lat.isFinite && lon.isFinite && abs(lat)<=90 && abs(lon)<=180}
    var vector:SIMD3<Double> {
        let a=lat*Double.pi/180,b=lon*Double.pi/180
        return .init(cos(a)*cos(b),cos(a)*sin(b),sin(a))
    }
}
/// Parses only a bounded UTF-8 GPX document; no entities, external resolution or invented times.
final class ReferenceGPX: NSObject, XMLParserDelegate {
    static let limit=8192, maxBytes=16*1024*1024
    private var stack=[String](),space="",shape="",depth=0,seen=false,invalid=false
    private var points=[RoutePosition]()
    static func read(_ data:Data)throws->[RoutePosition] {
        guard data.count<=maxBytes, let xml=String(data:data,encoding:.utf8),
              !xml.contains("\u{0}"), !xml.contains("<!DOCTYPE"), !xml.contains("<!ENTITY") else {throw LogError.invalid}
        let delegate=ReferenceGPX(),parser=XMLParser(data:data)
        parser.shouldProcessNamespaces=true
        parser.shouldResolveExternalEntities=false
        parser.externalEntityResolvingPolicy = .never
        parser.delegate=delegate
        guard parser.parse(), !delegate.invalid,delegate.stack.isEmpty,delegate.points.count>=2 else {throw LogError.invalid}
        return delegate.points
    }
    static func open(_ url:URL)throws->[RoutePosition] {
        guard url.isFileURL else {throw LogError.invalid}
        let scoped=url.startAccessingSecurityScopedResource()
        defer {if scoped {url.stopAccessingSecurityScopedResource()}}
        let fh=try FileHandle(forReadingFrom:url);defer {try? fh.close()}
        var data=Data()
        while let part=try fh.read(upToCount:65536),!part.isEmpty {
            guard part.count<=maxBytes-data.count else {throw LogError.invalid}
            data.append(part)
        }
        return try read(data)
    }
    func parser(_ parser:XMLParser,didStartElement name:String,namespaceURI:String?,qualifiedName:String?,attributes:[String:String]=[:]) {
        func fail(){invalid=true;parser.abortParsing()}
        let ns=namespaceURI ?? "",parent=stack.last
        stack.append(name)
        if stack.count>64 {fail();return}
        if stack.count==1 {
            guard name=="gpx",["","http://www.topografix.com/GPX/1/1","http://www.topografix.com/GPX/1/0"].contains(ns) else {fail();return}
            space=ns;return
        }
        guard ns==space else {return}
        if name=="rte" || name=="trkseg" {
            guard !seen,(name=="rte" && parent=="gpx" && stack.count==2) ||
                    (name=="trkseg" && parent=="trk" && stack.count==3) else {fail();return}
            depth=stack.count;shape=name;seen=true
        } else if depth>0 && stack.count==depth+1 && name==(shape=="rte" ? "rtept":"trkpt") {
            guard points.count<Self.limit,let lat=Double(attributes["lat"] ?? ""),let lon=Double(attributes["lon"] ?? "") else {fail();return}
            let p=RoutePosition(lat:lat,lon:lon);guard p.valid else {fail();return};points.append(p)
        }
    }
    func parser(_ parser:XMLParser,didEndElement elementName:String,namespaceURI:String?,qualifiedName:String?) {
        if stack.count==depth {depth=0}
        _=stack.popLast()
    }
}
struct PlannedReference {
    let path:[RoutePosition]
    private let v:[SIMD3<Double>],normals:[SIMD3<Double>?],cosArc:[Double]
    var alerts:Bool
    private(set) var distance:Double?
    private var since:Int64?,alerted=false
    init(_ path:[RoutePosition],alerts:Bool=false)throws{
        guard (2...ReferenceGPX.limit).contains(path.count),path.allSatisfy(\.valid) else {throw LogError.invalid}
        self.path=path;self.alerts=alerts
        let vertices=path.map(\.vector)
        var n=[SIMD3<Double>?](),c=[Double]()
        for i in 1..<vertices.count {
            let a=vertices[i-1],b=vertices[i],normal=simd_cross(a,b),len=simd_length(normal)
            n.append(len>1e-10 ? normal/len:nil);c.append(simd_dot(a,b))
        }
        v=vertices;normals=n;cosArc=c
    }
    func meters(_ p:RoutePosition)->Double{
        let q=p.vector;var prev=simd_dot(q,v[0]),best=prev
        for i in normals.indices {
            let next=simd_dot(q,v[i+1]);best=max(best,next)
            if let n=normals[i],next>=cosArc[i]*prev,prev>=cosArc[i]*next {
                let s=simd_dot(q,n);best=max(best,sqrt(max(0,1-s*s)))
            }
            prev=next
        }
        return 6371008.8*acos(max(-1,min(1,best)))
    }
    mutating func reset(){since=nil;alerted=false;distance=nil}
    mutating func sample(_ p:Point,continuous:Bool)->Bool{
        if !continuous {reset()}
        guard let a=p.accuracyMeters,a.isFinite,(0...50).contains(a) else {distance=nil;since=nil;return false}
        let d=meters(.init(lat:p.latitude,lon:p.longitude));distance=d
        if d+a<60 {alerted=false;since=nil;return false}
        if d-a<=100 {since=nil;return false}
        if since==nil || p.timestampMs<since! {since=p.timestampMs}
        if !alerted && p.timestampMs-since!>=5000 {alerted=true;return alerts}
        return false
    }
}
enum SavedReference {
    static func url()throws->URL {
        let fm=FileManager.default
        var dir=try fm.url(for:.applicationSupportDirectory,in:.userDomainMask,appropriateFor:nil,create:true)
            .appendingPathComponent("PrivateReference",isDirectory:true)
        try fm.createDirectory(at:dir,withIntermediateDirectories:true)
        var values=URLResourceValues();values.isExcludedFromBackup=true;try dir.setResourceValues(values)
        return dir.appendingPathComponent("route.json")
    }
    static func save(_ points:[RoutePosition])throws {
        _=try PlannedReference(points)
        try JSONEncoder().encode(points).write(to:try url(),options:[.atomic,.completeFileProtection])
    }
    static func load()throws->[RoutePosition] {
        let location=try url()
        guard let size=try location.resourceValues(forKeys:[.fileSizeKey]).fileSize,size<=1024*1024 else {throw LogError.invalid}
        let points=try JSONDecoder().decode([RoutePosition].self,from:Data(contentsOf:location))
        _=try PlannedReference(points);return points
    }
}
struct ReferenceScreen:View {
    @EnvironmentObject var log:Recorder
    let segment:[Point]
    @State private var candidate=[RoutePosition]()
    @State private var picking=false
    @State private var save=false
    @State private var alerts=false
    @State private var issue=""
    @State private var busy=false
    @State private var removing=false
    @State private var hasSaved=false
    init(segment:[Point]) {self.segment=segment}
    private func updateSaved(){hasSaved=(try? SavedReference.url()).map{FileManager.default.fileExists(atPath:$0.path)} ?? false}
    var body:some View {
        Form {
            Section("Choose a reference") {
                Button("Open GPX reference"){picking=true}
                Button("Use selected recorded segment"){
                    candidate=segment.map{RoutePosition(lat:$0.latitude,lon:$0.longitude)}; save=false;alerts=false;issue=""
                }.disabled(!(2...ReferenceGPX.limit).contains(segment.count))
                if hasSaved {
                    Button("Open saved reference"){
                        do {candidate=try SavedReference.load();save=false;alerts=false;issue=""}
                        catch {issue="Could not read saved reference."}
                    }
                    Button("Remove saved reference",role:.destructive){removing=true}
                }
                Text("One GPX route or track segment, 2–8,192 points. No timestamps needed. This view uses no map tiles or directions.").font(.footnote)
            }
            if !candidate.isEmpty {
                Section("Preview · \(candidate.count) points") {
                    RouteSketch(points:candidate).frame(height:155)
                    Toggle("Notify me when off route",isOn:$alerts)
                    Toggle(hasSaved ? "Replace saved reference":"Save private reference",isOn:$save)
                    Button("Use reference") {
                        busy=true
                        Task { @MainActor in
                            defer{busy=false}
                            do {
                                var allow=false
                                if alerts {allow=(try? await UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound])) ?? false}
                                let route=try PlannedReference(candidate,alerts:allow)
                                if save {try SavedReference.save(candidate);updateSaved()}
                                log.reference=route;candidate=[];save=false
                                issue=alerts && !allow ? "Notifications are off. On-screen comparison still works.":""
                            } catch {issue="Could not use the reference."}
                        }
                    }
                    Text("Does not start tracking. A saved reference stays out of history and backups. Replace or remove it here.").font(.footnote)
                }
            }
            if let route=log.reference {
                Section("Active reference") {
                    RouteSketch(points:route.path).frame(height:155)
                    Text(route.distance.map{"Distance from line: "+log.units.distance($0)} ?? "Waiting for an accurate recorded fix.")
                    Text("\(log.units.distance(100)) corridor. No alerts for accuracy worse than \(log.units.distance(50)). This line does not account for roads or obstacles.").font(.footnote)
                    Button("End reference"){log.reference=nil}
                }
            }
            if !issue.isEmpty {Text(issue)}
        }.navigationTitle("Reference route").onAppear{updateSaved()}.disabled(busy)
        .fileImporter(isPresented:$picking,allowedContentTypes:[.data],allowsMultipleSelection:false){result in
            guard case .success(let urls)=result,let url=urls.first else {return}
            busy=true
            Task { @MainActor in
                defer{busy=false}
                do{candidate=try await Task.detached{try ReferenceGPX.open(url)}.value;save=false;alerts=false;issue=""}
                catch {candidate=[];issue="Use a valid UTF-8 GPX with one route or segment, up to 8,192 points and 16 MiB."}
            }
        }.confirmationDialog("Remove the local copy and end active reference guidance?",isPresented:$removing,titleVisibility:.visible){
            Button("Remove",role:.destructive){
                do {try FileManager.default.removeItem(at:try SavedReference.url());candidate=[];log.reference=nil;updateSaved()}
                catch {issue="Could not remove saved reference."}
            }
        }
    }
}
private struct RouteSketch:View {
    let points:[RoutePosition]
    var body:some View {
        Canvas {ctx,size in
            guard let first=points.first else{return}
            var prev=first.lon,x=0.0;let aspect=max(0.01,cos(first.lat*Double.pi/180))
            var xy=[CGPoint](); var bounds=CGRect.null
            for p in points {
                var dx=p.lon-prev;if dx>180{dx-=360};if dx < -180{dx+=360}
                prev=p.lon;x+=dx*aspect
                let q=CGPoint(x:x,y:-p.lat);xy.append(q);bounds=bounds.union(CGRect(origin:q,size:.zero))
            }
            let scale=min((size.width-16)/max(bounds.width,0.000001),(size.height-16)/max(bounds.height,0.000001))
            var path=Path()
            for (i,p) in xy.enumerated(){
                let screen=CGPoint(x:(p.x-bounds.midX)*scale+size.width/2,y:(p.y-bounds.midY)*scale+size.height/2)
                if i==0 {path.move(to:screen)}else{path.addLine(to:screen)}
            }
            ctx.stroke(path,with:.color(.pink),lineWidth:3)
        }.accessibilityLabel("Reference route sketch, not a navigation map")
    }
}
