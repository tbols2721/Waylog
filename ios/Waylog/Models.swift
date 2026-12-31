import Foundation
import CoreLocation
import SQLite3
import Security

enum LogError: Error { case storage, invalid, upload, unavailable }
extension Date {
    var ms: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
    init(ms: Int64) { self.init(timeIntervalSince1970: Double(ms)/1000) }
}
struct Point: Codable, Identifiable, Equatable {
    var sessionId: Int64
    var timestampMs: Int64
    var latitude: Double
    var longitude: Double
    var intervalSeconds: Int? = 5
    var accuracyMeters: Double?
    var altitudeMeters: Double?
    var speedMetersPerSecond: Double?
    var bearingDegrees: Double?
    var segmentStart: Bool? = false
    var localSteps: Int?
    var breakBefore: Bool?
    var timestampUtc: String?
    var timestampLocal: String?
    var id: String { "\(sessionId)/\(timestampMs)" }
    var date: Date { Date(ms: timestampMs) }
    var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
    var location: CLLocation { .init(latitude: latitude, longitude: longitude) }
    func distance(_ other: Point) -> Double { location.distance(from: other.location) }
    func joins(_ a: Point) -> Bool {
        let delta=timestampMs-a.timestampMs
        return segmentStart != true && breakBefore != true && sessionId==a.sessionId && delta>0 &&
            delta<=max(30000,2500*Int64(max(intervalSeconds ?? 5,a.intervalSeconds ?? 5))) &&
            distance(a)<=max(150,Double(delta)*0.4)
    }
    func bearing(_ dest: Point) -> Int {
        let k=Double.pi/180, phi=latitude*k, other=dest.latitude*k, dx=(dest.longitude-longitude)*k
        return Int((atan2(sin(dx)*cos(other),cos(phi)*sin(other)-sin(phi)*cos(other)*cos(dx))/k+360).rounded())%360
    }
    var label: String { String(format:"%.4f, %.4f",latitude,longitude) }
    var cell: Int64 {
        let row=floor((latitude+90)*1000)
        return Int64(row)*400000+Int64(floor((longitude+180)*1000*cos(((row+0.5)/1000-90)*Double.pi/180)))
    }
}
extension Array where Element == Point {
    // Rank by spherical distance without allocating CLLocation objects for every sample.
    func nearest(to c: CLLocationCoordinate2D) -> Int? {
        let halfRad=Double.pi/360,latScale=cos(c.latitude*2*halfRad)
        var index:Int?,score=Double.infinity
        for (i,p) in enumerated() {
            let y=sin((p.latitude-c.latitude)*halfRad),x=sin((p.longitude-c.longitude)*halfRad)
            let distance=y*y+latScale*cos(p.latitude*2*halfRad)*x*x
            if distance<score {index=i;score=distance}
        }
        return index
    }
}
struct Place: Codable, Identifiable {
    var id=UUID()
    var name: String
    var point: Point
    var radius: Double
    var privacy: Int  // 0 public, 1 omit from exports, 2 also pause recording
    var reminder: Int // 0 none, 1 enter, 2 leave, 3 both
    func contains(_ p: Point) -> Bool { point.distance(p)<=radius }
}

// Keychain item is local to this device; never part of GPS exports, iCloud sync,
// ordinary place preferences, or a migratable device backup.
struct HomePlace: Codable {
    var address:String
    var latitude:Double
    var longitude:Double
    var radius:Double=100
    var privacy:Int=1
    var place:Place {
        Place(name:"Home",point:Point(sessionId:0,timestampMs:0,latitude:latitude,longitude:longitude),
              radius:radius,privacy:privacy,reminder:0)
    }
    var valid:Bool {
        latitude.isFinite && longitude.isFinite && CLLocationCoordinate2DIsValid(place.point.coordinate)
        && radius.isFinite && (25...5000).contains(radius) && (0...2).contains(privacy)
    }
    private static var query:[String:Any] {
        [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:"ios.waylog.local.home",
         kSecAttrAccount as String:"home",kSecAttrSynchronizable as String:false]
    }
    static func load() throws -> Self? {
        var q=query
        q[kSecReturnData as String]=true
        var result:CFTypeRef?
        let status=SecItemCopyMatching(q as CFDictionary,&result)
        if status==errSecItemNotFound {return nil}
        guard status==errSecSuccess,let data=result as? Data else {throw LogError.storage}
        let value=try JSONDecoder().decode(Self.self,from:data)
        guard value.valid else {throw LogError.invalid}
        return value
    }
    static func save(_ value:Self?) throws {
        guard let value else {
            let status=SecItemDelete(query as CFDictionary)
            guard status==errSecSuccess || status==errSecItemNotFound else {throw LogError.storage}
            return
        }
        guard value.valid else {throw LogError.invalid}
        let data=try JSONEncoder().encode(value)
        var q=query
        q[kSecValueData as String]=data
        q[kSecAttrAccessible as String]=kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status=SecItemAdd(q as CFDictionary,nil)
        if status==errSecDuplicateItem {
            guard SecItemUpdate(query as CFDictionary,[kSecValueData as String:data] as CFDictionary)==errSecSuccess
            else {throw LogError.storage}
        } else if status != errSecSuccess {throw LogError.storage}
    }
}
struct Gate: Codable, Identifiable {
    var id=UUID()
    var name: String
    var a: Point
    var b: Point
    func crosses(_ c: Point,_ d: Point) -> Bool {
        func wrap(_ x: Double) -> Double { x-360*(x/360).rounded() }
        let x=wrap(b.longitude-a.longitude), y=b.latitude-a.latitude
        let px=wrap(c.longitude-a.longitude),py=c.latitude-a.latitude
        let qx=wrap(d.longitude-a.longitude),qy=d.latitude-a.latitude
        let s=x*py-y*px, t=x*qy-y*qx
        guard s != 0, s*t<=0,abs(px-qx)<180 else { return false }
        let w=s/(s-t)
        let along=abs(x)>abs(y) ? (px+(qx-px)*w)/x : (py+(qy-py)*w)/y
        return along>=0 && along<=1
    }
}
struct RouteFile: Codable {
    var schemaVersion=1
    var points: [Point]
    var pointCount: Int?
    var exportedAtUtc: String?
    var coordinateSystem: String? = "WGS84"
    var requestedIntervalSeconds: Int?
    init(_ input: [Point], places: [Place]) {
        var last: Point?
        let stamp=ISO8601DateFormatter()
        stamp.formatOptions=[.withInternetDateTime,.withFractionalSeconds]
        let local=ISO8601DateFormatter()
        local.formatOptions=stamp.formatOptions
        local.timeZone = .current
        points=[]
        for var p in input {
            if places.contains(where:{ $0.privacy>0 && $0.contains(p) }) {last=nil;continue}
            p.localSteps=nil
            p.segmentStart=last.map { !p.joins($0) } ?? true
            p.breakBefore=p.segmentStart
            p.timestampUtc=stamp.string(from:p.date)
            if p.timestampLocal==nil {p.timestampLocal=local.string(from:p.date)}
            points.append(p);last=p
        }
        pointCount=points.count
        requestedIntervalSeconds=points.first?.intervalSeconds ?? 5
        exportedAtUtc=ISO8601DateFormatter().string(from:Date())
    }
    static func read(_ data: Data) throws -> [Point] {
        let file=try JSONDecoder().decode(RouteFile.self,from:data)
        guard file.schemaVersion==1, file.pointCount==nil || file.pointCount==file.points.count else {throw LogError.invalid}
        return try file.points.map { p in
            guard CLLocationCoordinate2DIsValid(p.coordinate),p.timestampMs>=0,p.timestampMs<=253402300799000,
                  (1...300).contains(p.intervalSeconds ?? 5) else {throw LogError.invalid}
            var safe=p;safe.localSteps=nil
            return safe
        }
    }
}
struct Period: Equatable {
    var start: Date
    var end: Date
    var title: String
    static func recent(_ days: Int=1) -> Period {
        let calendar=Calendar.current,midnight=calendar.startOfDay(for: Date())
        return .init(start:calendar.date(byAdding:.day,value:1-days,to:midnight)!,
                     end:calendar.date(byAdding:.day,value:1,to:midnight)!,title:days==1 ? "Today" : "Last \(days) days")
    }
    static let all=Period(start: Date(timeIntervalSince1970:0),end:.distantFuture,title:"All time")
    func includes(_ p: Point) -> Bool {p.date>=start && p.date<end}
}

// One SQLite commit per delivered GPS sample. Raw health summaries never enter this store.
actor RouteLog {
    private let testURL: URL?
    init(url: URL?=nil) {testURL=url}
    private var handle: OpaquePointer?
    private func db() throws -> OpaquePointer {
        if let handle {return handle}
        let folder=try FileManager.default.url(for:.applicationSupportDirectory,in:.userDomainMask,appropriateFor:nil,create:true)
        var url=testURL ?? folder.appendingPathComponent("routes.sqlite")
        var raw: OpaquePointer?
        guard sqlite3_open(url.path,&raw)==SQLITE_OK,let raw else {sqlite3_close(raw);throw LogError.storage}
        guard sqlite3_exec(raw,"PRAGMA journal_mode=WAL; CREATE TABLE IF NOT EXISTS fixes(t INTEGER,s INTEGER,payload BLOB NOT NULL,PRIMARY KEY(t,s));",nil,nil,nil)==SQLITE_OK else {
            sqlite3_close(raw);throw LogError.storage
        }
        var flags=URLResourceValues();flags.isExcludedFromBackup=true
        try? url.setResourceValues(flags)
        handle=raw;return raw
    }
    func append(_ rows: [Point]) throws {
        let db=try db()
        var s: OpaquePointer?
        guard sqlite3_prepare_v2(db,"INSERT OR IGNORE INTO fixes VALUES(?,?,?)",-1,&s,nil)==SQLITE_OK else {throw LogError.storage}
        defer {sqlite3_finalize(s)}
        let encoder=JSONEncoder()
        if rows.count>1 && sqlite3_exec(db,"BEGIN IMMEDIATE",nil,nil,nil) != SQLITE_OK {throw LogError.storage}
        do {
            for p in rows {
                sqlite3_reset(s)
                sqlite3_bind_int64(s,1,p.timestampMs);sqlite3_bind_int64(s,2,p.sessionId)
                let data=try encoder.encode(p)
                let result=data.withUnsafeBytes { bytes -> Int32 in
                    guard sqlite3_bind_blob(s,3,bytes.baseAddress,Int32(bytes.count),nil)==SQLITE_OK else {return SQLITE_ERROR}
                    let status=sqlite3_step(s);sqlite3_clear_bindings(s);return status
                }
                guard result==SQLITE_DONE else {throw LogError.storage}
            }
            if rows.count>1 && sqlite3_exec(db,"COMMIT",nil,nil,nil) != SQLITE_OK {throw LogError.storage}
        } catch {
            if rows.count>1 {sqlite3_exec(db,"ROLLBACK",nil,nil,nil)}
            throw error
        }
    }
    func load(_ range: Period) throws -> [Point] {
        let db=try db()
        var s: OpaquePointer?
        guard sqlite3_prepare_v2(db,"SELECT payload FROM fixes WHERE t>=? AND t<? ORDER BY t,s",-1,&s,nil)==SQLITE_OK else {throw LogError.storage}
        defer {sqlite3_finalize(s)}
        sqlite3_bind_int64(s,1,range.start.ms);sqlite3_bind_int64(s,2,range.end.ms)
        let decoder=JSONDecoder()
        var rows=[Point]()
        while true {
            let result=sqlite3_step(s)
            if result==SQLITE_DONE {return rows}
            guard result==SQLITE_ROW,let base=sqlite3_column_blob(s,0) else {throw LogError.storage}
            rows.append(try decoder.decode(Point.self,from:Data(bytes:base,count:Int(sqlite3_column_bytes(s,0)))))
        }
    }
    // Summaries and place queries share the indexed local range but never retain a day's raw fixes.
    func readDay(_ range:Period,places:[Place]) throws -> ObservedDay {
        let db=try db()
        var q:OpaquePointer?
        guard sqlite3_prepare_v2(db,"SELECT payload FROM fixes WHERE t>=? AND t<? ORDER BY t,s",-1,&q,nil)==SQLITE_OK else {throw LogError.storage}
        defer {sqlite3_finalize(q)}
        sqlite3_bind_int64(q,1,range.start.ms);sqlite3_bind_int64(q,2,range.end.ms)
        let decoder=JSONDecoder()
        var result=ObservedDay(places),read=0
        while true {
            if read % 256 == 0 {try Task.checkCancellation()}
            let r=sqlite3_step(q)
            if r==SQLITE_DONE {result.finish();return result}
            guard r==SQLITE_ROW,let p=sqlite3_column_blob(q,0) else {throw LogError.storage}
            result.add(try decoder.decode(Point.self,from:Data(bytes:p,count:Int(sqlite3_column_bytes(q,0)))))
            read+=1
        }
    }
    func recordedDate(before:Date) throws -> Date? {
        let db=try db()
        var q:OpaquePointer?
        guard sqlite3_prepare_v2(db,"SELECT t FROM fixes WHERE t<? ORDER BY t DESC LIMIT 1",-1,&q,nil)==SQLITE_OK else {throw LogError.storage}
        defer {sqlite3_finalize(q)}
        sqlite3_bind_int64(q,1,before.ms)
        switch sqlite3_step(q) {
        case SQLITE_DONE:return nil
        case SQLITE_ROW:return Date(ms:sqlite3_column_int64(q,0))
        default:throw LogError.storage
        }
    }
    func export(_ range: Period,places: [Place]) throws -> Data {
        try JSONEncoder().encode(RouteFile(load(range),places:places))
    }
    func erase() throws {
        guard sqlite3_exec(try db(),"DELETE FROM fixes",nil,nil,nil)==SQLITE_OK else {throw LogError.storage}
    }
    deinit {sqlite3_close(handle)}
}
// Presentation only; stored GPS values and privacy geometry remain SI.
enum MeasurementUnits: String, CaseIterable, Hashable {
    case metric, standard
    var title: String { self == .metric ? "Metric (km, km/h, m)" : "Standard (mi, mph, ft)" }
    var largeMeters: Double { self == .metric ? 1000 : 1609.344 }
    var smallMeters: Double { self == .metric ? 1 : 0.3048 }
    var largeLabel: String { self == .metric ? "km" : "mi" }
    var smallLabel: String { self == .metric ? "m" : "ft" }
    var speedLabel: String { self == .metric ? "km/h" : "mph" }
    func heightValue(_ meters:Double)->Double { meters/smallMeters }
    func height(_ meters:Double?)->String {
        guard let meters,meters.isFinite else{return "—"}
        return String(format:"%.0f %@",heightValue(meters),smallLabel)
    }
    func distance(_ meters:Double)->String {
        guard meters.isFinite else{return "—"}
        return meters>=largeMeters ? String(format:"%.2f %@",meters/largeMeters,largeLabel) : height(meters)
    }
    func speed(_ mps:Double)->String {
        guard mps.isFinite else{return "—"}
        return String(format:"%.1f %@",mps*(self == .metric ? 3.6 : 1/0.44704),speedLabel)
    }
    static func selected(_ defaults:UserDefaults = .standard)->Self {
        Self(rawValue:defaults.string(forKey:"measurementUnits") ?? "") ?? .metric
    }
}
func distanceText(_ m: Double, units:MeasurementUnits = .metric) -> String {
    units.distance(m)
}
func elapsedText(_ seconds: Double) -> String {
    let value=Int(max(0,seconds))
    return value>=3600 ? "\(value/3600)h \(value/60%60)m" : "\(value/60)m \(value%60)s"
}
