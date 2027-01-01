import SwiftUI
import CoreLocation
import CoreMotion
import UserNotifications

// Every delivered fix is checked for privacy before applying the recording cadence.
// A pause breaks the route even when the private fix would otherwise be sampled out.
struct RecordingFixPolicy {
    enum Decision {
        case ignored
        case notAuthorized
        case privateZone
        case accepted(Point, TimeInterval)
    }

    private var session: Int64?
    private var lastObserved: Date?
    private var lastAccepted: Date?
    private var beginsSegment=true

    static func permits(_ status: CLAuthorizationStatus,_ accuracy: CLAccuracyAuthorization) -> Bool {
        (status == .authorizedWhenInUse || status == .authorizedAlways) && accuracy == .fullAccuracy
    }
    mutating func start(session: Int64) {
        self.session=session;lastObserved=nil;lastAccepted=nil;beginsSegment=true
    }
    mutating func stop() {
        session=nil;lastObserved=nil;lastAccepted=nil;beginsSegment=true
    }

    mutating func decide(_ location: CLLocation,authorization: CLAuthorizationStatus,
                         accuracy: CLAccuracyAuthorization,interval: Int,places: [Place]) -> Decision {
        guard let session else {return .ignored}
        guard Self.permits(authorization,accuracy) else {stop();return .notAuthorized}
        guard location.horizontalAccuracy.isFinite,location.horizontalAccuracy>=0,
              CLLocationCoordinate2DIsValid(location.coordinate),
              location.timestamp.timeIntervalSince1970.isFinite,
              location.timestamp.timeIntervalSince1970>=0,
              location.timestamp.timeIntervalSince1970<=253402300799,
              location.timestamp.ms>=session,
              lastObserved.map({location.timestamp>$0}) ?? true else {return .ignored}
        lastObserved=location.timestamp

        var point=Point(sessionId:session,timestampMs:location.timestamp.ms,latitude:location.coordinate.latitude,
            longitude:location.coordinate.longitude,intervalSeconds:interval,accuracyMeters:location.horizontalAccuracy,
            altitudeMeters:location.verticalAccuracy>=0 ? location.altitude:nil,
            speedMetersPerSecond:location.speed>=0 ? location.speed:nil,bearingDegrees:location.course>=0 ? location.course:nil)
        if places.contains(where:{$0.privacy==2 && $0.contains(point)}) {
            lastAccepted=nil;beginsSegment=true
            return .privateZone
        }

        let elapsed=lastAccepted.map{location.timestamp.timeIntervalSince($0)} ?? Double.infinity
        guard elapsed>=Double(interval)-0.2 else {return .ignored}
        lastAccepted=location.timestamp
        point.segmentStart=beginsSegment;beginsSegment=false
        return .accepted(point,elapsed)
    }
}

@MainActor
final class Recorder: NSObject,ObservableObject,@preconcurrency CLLocationManagerDelegate {
    let database=RouteLog()
    let manager=CLLocationManager()
    // Creating CMPedometer can trigger the system motion permission dialog.
    // Leave it uninitialized until the user opts in and starts a recording.
    private(set) var counter:CMPedometer?
    @Published var recording=false
    @Published var status="Stopped"
    @Published var problem: String?
    @Published var range=Period.recent()
    @Published var points=[Point]()
    @Published var stats=Analysis()
    @Published var generationShown=0
    @Published var selected: Point?
    @Published var latest: Point?
    @Published var guide: Direction?
    @Published var reference: PlannedReference?
    // A damaged existing privacy policy is not equivalent to no saved zones.
    static func savedPlaces(_ defaults:UserDefaults)throws->[Place] {
        guard let value=defaults.object(forKey:"places") else {return []}
        guard let data=value as? Data else {throw LogError.invalid}
        let sites=try JSONDecoder().decode([Place].self,from:data)
        guard sites.allSatisfy({CLLocationCoordinate2DIsValid($0.point.coordinate) &&
            $0.radius.isFinite && $0.radius>0 && (0...2).contains($0.privacy)}) else {throw LogError.invalid}
        return sites
    }
    @Published private(set) var placesUnavailable=false
    var privacyUnavailable:Bool {homeUnavailable || placesUnavailable}
    @Published var places=[Place]() {didSet {
        guard !placesUnavailable else {return}
        do {defaults.set(try JSONEncoder().encode(places),forKey:"places")}
        catch {placesUnavailable=true;if recording {stop()}}
        inside.removeAll()
    }}
    func resetUnreadablePlaces() {
        guard placesUnavailable else {return}
        defaults.removeObject(forKey:"places");placesUnavailable=false;places=[]
    }
    @Published private(set) var home:HomePlace?
    @Published private(set) var homeUnavailable=false
    var allPlaces:[Place] {(home.map{[$0.place]} ?? [])+places}
    func exportPlaces() throws -> [Place] {
        guard !privacyUnavailable else {throw LogError.storage}
        return allPlaces
    }
    func setHome(_ value:HomePlace?) throws {
        try HomePlace.save(value)
        home=value;homeUnavailable=false
        inside.removeAll()
        if !recording {load(range)}
    }
    @Published var gates=[Gate]() {didSet {store("gates",gates)}}
    @Published var interval=5 {didSet{UserDefaults.standard.set(interval,forKey:"interval");if recording {batteryEnd();batteryStart()}}}
    @Published var countSteps=false {didSet{UserDefaults.standard.set(countSteps,forKey:"walk");pedometer()}}
    @Published var units=MeasurementUnits.selected() {didSet {
        UserDefaults.standard.set(units.rawValue,forKey:"measurementUnits")
        if let latest, var copy=guide {copy.update(latest,units:units);guide?.message=copy.message}
    }}
    @Published var follow=true
    private var inside=[UUID:Bool](),hit=[UUID:Date]()
    private var previous: Point?
    private var pending=false,loading=false
    private var fixPolicy=RecordingFixPolicy()
    private var stepCount=0,lastSteps: Int?,counterID=0
    private var generation=0
    private var startCharge:Float?,startDate:Date?,startSeconds=5
    private var observer:NSObjectProtocol?
    private var pausedForZone=false
    private var readTask:Task<Void,Never>?
    private var late=[Point]()
    private let defaults=UserDefaults.standard
    private let localDate:ISO8601DateFormatter = {
        let format=ISO8601DateFormatter()
        format.formatOptions=[.withInternetDateTime,.withFractionalSeconds]
        return format
    }()

    override init() {
        super.init()
        manager.delegate=self
        manager.desiredAccuracy=kCLLocationAccuracyBest
        manager.distanceFilter=kCLDistanceFilterNone
        manager.pausesLocationUpdatesAutomatically=false
        manager.showsBackgroundLocationIndicator=true
        do {places=try Self.savedPlaces(defaults)} catch {placesUnavailable=true}
        do {home=try HomePlace.load()} catch {homeUnavailable=true}
        gates=read("gates") ?? []
        countSteps=defaults.bool(forKey:"walk")
        interval=min(300,max(1,defaults.object(forKey:"interval") as? Int ?? 5))
        observer=NotificationCenter.default.addObserver(forName:UIDevice.batteryStateDidChangeNotification,object:nil,queue:.main){[weak self] _ in
            Task { @MainActor in self?.batteryStart() }
        }
        load(.recent())
    }
    private func store<T:Encodable>(_ key:String,_ value:T) {defaults.set(try? JSONEncoder().encode(value),forKey:key)}
    private func read<T:Decodable>(_ key:String)->T? {
        guard let d=defaults.data(forKey:key) else {return nil}
        return try? JSONDecoder().decode(T.self,from:d)
    }
    func load(_ next:Period) {
        range=next;selected=nil;generation+=1;loading=true;late=[]
        readTask?.cancel()
        let number=generation,locations=allPlaces
        readTask=Task {
            do {
                var data=try await database.load(next)
                guard generation==number else {return}
                let analysis=await Task.detached(priority:.userInitiated) { [data] in Analysis(data,places:locations) }.value
                guard generation==number else {return}
                let additions=late.filter{row in data.last.map{$0.timestampMs<row.timestampMs} ?? true}
                data.append(contentsOf:additions)
                stats=additions.isEmpty ? analysis : Analysis(data,places:locations)
                points=data;late=[];loading=false;generationShown+=1
            } catch {if generation==number {loading=false;problem="Unable to read history."}}
        }
    }
    func start() {
        guard !recording else {return}
        guard !privacyUnavailable else {problem="Privacy settings are unavailable. Check Home and saved places before recording.";return}
        switch manager.authorizationStatus {
        case .notDetermined: pending=true;manager.requestWhenInUseAuthorization()
        case .authorizedWhenInUse,.authorizedAlways:
            pending=false
            guard manager.accuracyAuthorization == .fullAccuracy else {problem="Enable Precise Location in Settings to record.";return}
            if range.title != "Today" {load(.recent())}
            follow=true;fixPolicy.start(session:Date().ms);previous=nil;latest=nil
            recording=true;pausedForZone=false;status="Finding GPS"
            UIDevice.current.isBatteryMonitoringEnabled=true;batteryStart()
            manager.allowsBackgroundLocationUpdates=true
            manager.startUpdatingLocation();pedometer()
        default: pending=false;problem="Allow precise location while using Waylog in Settings."
        }
    }
    func stop() {
        pending=false;recording=false;fixPolicy.stop();status="Stopped";guide=nil;reference=nil;previous=nil;latest=nil;inside.removeAll()
        manager.stopUpdatingLocation();manager.allowsBackgroundLocationUpdates=false
        pedometer();batteryEnd();UIDevice.current.isBatteryMonitoringEnabled=false
    }
    private func stopForAuthorization() {
        stop()
        problem="Recording stopped because precise location access was lost. Restore access and start again."
    }
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if pending && manager.authorizationStatus != .notDetermined {start()}
        if recording && !RecordingFixPolicy.permits(manager.authorizationStatus,manager.accuracyAuthorization) {stopForAuthorization()}
    }
    func locationManager(_ manager: CLLocationManager,didFailWithError error:Error) {
        if (error as? CLError)?.code == .denied {
            if recording {stopForAuthorization()} else {stop()}
        } else if recording {status="Finding GPS";reference?.reset()}
    }
    func locationManager(_ manager: CLLocationManager,didUpdateLocations locations:[CLLocation]) {
        guard recording else {return}
        for location in locations {
            var point:Point
            let elapsed:TimeInterval
            switch fixPolicy.decide(location,authorization:manager.authorizationStatus,
                                    accuracy:manager.accuracyAuthorization,interval:interval,places:allPlaces) {
            case .ignored: continue
            case .notAuthorized: stopForAuthorization();return
            case .privateZone:
                status="Private zone";previous=nil;latest=nil;inside.removeAll()
                if !pausedForZone {pausedForZone=true;pedometer();guide=nil;reference?.reset()}
                continue
            case let .accepted(sample,duration):
                point=sample;elapsed=duration
            }
            if pausedForZone {pausedForZone=false;pedometer()}
            // Preserve the time zone of each fix even after the user travels.
            localDate.timeZone = .current
            point.timestampLocal=localDate.string(from:location.timestamp)
            if let old=previous,point.joins(old) {
                if countSteps,let before=lastSteps,CMPedometer.isStepCountingAvailable(),CMPedometer.authorizationStatus() == .authorized {
                    let walking=location.speed<=3.5 && point.distance(old)<=elapsed*3.5+location.horizontalAccuracy+(old.accuracyMeters ?? 10)
                    point.localSteps=walking ? max(0,stepCount-before):0
                }
                if location.horizontalAccuracy<=65 && (old.accuracyMeters ?? 100)<=65 {
                    for gate in gates where gate.crosses(old,point) && point.date.timeIntervalSince(hit[gate.id] ?? .distantPast)>30 {
                        hit[gate.id]=point.date;notify("Crossed "+gate.name)
                    }
                }
            } else {inside.removeAll()}
            lastSteps=stepCount
            for place in places where place.reminder>0 && place.privacy != 2 {
                let distance=place.point.distance(point)
                guard location.horizontalAccuracy<=65 else {inside.removeValue(forKey:place.id);continue}
                if abs(distance-place.radius)<=min(place.radius/4,max(3,location.horizontalAccuracy)) {continue}
                let now=distance<place.radius
                if let was=inside[place.id],was != now,place.reminder==3 || place.reminder==(now ? 1:2) {
                    notify((now ? "Arrived at ":"Left ")+place.name)
                }
                inside[place.id]=now
            }
            let continuous=previous.map{point.joins($0)} ?? false
            if reference?.sample(point,continuous:continuous)==true {
                notify("You appear to be away from your reference route. Check when safe.")
            }
            previous=point;latest=point;status="Recording";guide?.update(point,units:units)
            if range.title=="Today" && point.date>=range.end {load(.recent())}
            let saved=point
            Task {
                do {
                    try await database.append([saved])
                    if range.includes(saved) {
                        if loading {late.append(saved)}
                        else if points.last?.id != saved.id {stats.extend(saved,after:points.last);points.append(saved)}
                    }
                    await syncIfDue()
                } catch {stop();problem="Recording stopped because a point could not be saved."}
            }
        }
    }
    private func pedometer() {
        counter?.stopUpdates();counter=nil;stepCount=0;lastSteps=nil;counterID+=1
        guard recording,countSteps,!pausedForZone,CMPedometer.isStepCountingAvailable() else {return}
        let pedometer=CMPedometer()
        counter=pedometer
        let id=counterID
        pedometer.startUpdates(from:Date()){[weak self] event,error in
            let total=event?.numberOfSteps.intValue
            Task { @MainActor in
                guard let self,self.counterID==id else {return}
                if let total {self.stepCount=total}
                else {self.countSteps=false;self.problem="Step tracking unavailable. Check Motion & Fitness access."}
            }
        }
    }
    func alerts() {UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound]){_,_ in}}
    private func notify(_ text:String) {
        let content=UNMutableNotificationContent()
        content.title="Waylog";content.body=text;content.sound = .default
        UNUserNotificationCenter.current().add(.init(identifier:UUID().uuidString,content:content,trigger:nil))
    }
    private func batteryStart() {
        guard recording else {return}
        startCharge=nil;startDate=nil
        if UIDevice.current.batteryState == .unplugged && UIDevice.current.batteryLevel>=0 {
            startCharge=UIDevice.current.batteryLevel;startDate=Date();startSeconds=interval
        }
    }
    private func batteryEnd() {
        guard let begin=startDate,let level=startCharge,UIDevice.current.batteryState == .unplugged else {return}
        startCharge=nil;startDate=nil
        let drop=Double(level-UIDevice.current.batteryLevel)*100
        guard drop>=0,UIDevice.current.batteryLevel>=0 else {return}
        let key="charge\(startSeconds)"
        defaults.set(defaults.double(forKey:key)+drop,forKey:key)
        defaults.set(defaults.double(forKey:key+"t")+Date().timeIntervalSince(begin),forKey:key+"t")
    }
    func rate(_ seconds:Int) -> Double? {
        let key="charge\(seconds)"
        var drop=defaults.double(forKey:key),time=defaults.double(forKey:key+"t")
        if let startCharge,let startDate,startSeconds==seconds,UIDevice.current.batteryLevel>=0 {
            time+=Date().timeIntervalSince(startDate);drop+=Double(startCharge-UIDevice.current.batteryLevel)*100
        }
        return time>=1800 && drop>=1.99 ? drop*3600/time : nil
    }
    var syncing=false
    @Published var syncState=""
}

extension Analysis {
    // Fast path for the visible recording. Recompute richer reports only when opened.
    mutating func extend(_ p:Point,after last:Point?) {
        if let n=p.localSteps {steps+=n;stepSamples+=1}
        if let last,p.joins(last) {
            distance+=last.distance(p);seconds+=p.date.timeIntervalSince(last.date)
            if !segments.isEmpty {segments[segments.count-1].append(p)}
        } else {segments.append([p])}
    }
}
