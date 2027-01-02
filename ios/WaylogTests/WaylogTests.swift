import XCTest
import CoreLocation
import CryptoKit
@testable import Waylog

final class WaylogTests:XCTestCase {
    func testBundledChangelogMatchesCurrentVersion() throws {
        let releases=try ChangeCatalog.load()
        XCTAssertEqual(releases.first?.version, Bundle.main.object(forInfoDictionaryKey:"CFBundleShortVersionString") as? String)
        XCTAssertTrue(releases.contains{ $0.version=="2.3.3" && $0.changes.contains{ $0.text.contains("What's new") } })
        XCTAssertTrue(releases.contains{ $0.version=="2.3.2" && $0.changes.contains{ $0.text.contains("Explore as well as Settings") } })
        XCTAssertFalse(releases.flatMap(\.changes).contains{ $0.text.contains("Spatial & safety") })
    }

    func testBundledHelpSearchIsPlatformSpecific() throws {
        let entries = try HelpCatalog.load()
        XCTAssertEqual(entries.count, 16)
        let shared = ["start","history","trouble","reference","places","checkpoints","day-search","appearance","privacy","viewer","github","health"]
        XCTAssertTrue(Set(shared).isSubset(of:Set(entries.map(\.id))))
        XCTAssertTrue(entries.contains { $0.id == "gps-ios" && $0.matches("GPS battery") })
        XCTAssertFalse(entries.contains { $0.id == "sensor" || $0.id == "gps-android" })
        XCTAssertFalse(entries.contains { $0.matches("zzzznoresults") })
        XCTAssertTrue(entries.contains { $0.id == "privacy" && $0.matches("home export") })
    }

    func testBoundedRouteImportChecksBytesAndRowsBeforeAppend()throws {
        let pts=[Point(sessionId:1,timestampMs:1000,latitude:1,longitude:2),Point(sessionId:1,timestampMs:2000,latitude:1,longitude:3)]
        let data=try JSONEncoder().encode(RouteFile(pts,places:[]))
        let url=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try data.write(to:url);defer{try? FileManager.default.removeItem(at:url)}
        XCTAssertEqual(try RouteFile.open(url,maxBytes:data.count,maxPoints:2).count,2)
        XCTAssertThrowsError(try RouteFile.open(url,maxBytes:data.count-1,maxPoints:2))
        XCTAssertThrowsError(try RouteFile.read(data,maxBytes:data.count,maxPoints:1))
        var obj=try XCTUnwrap(JSONSerialization.jsonObject(with:data) as? [String:Any])
        obj.removeValue(forKey:"pointCount")
        let undeclared=try JSONSerialization.data(withJSONObject:obj)
        XCTAssertThrowsError(try RouteFile.read(undeclared,maxPoints:1))
    }
    @MainActor func testUnreadablePlaceRulesAreNotAnEmptyPolicy()throws {
        let suite="WaylogSynthetic."+UUID().uuidString
        let d=try XCTUnwrap(UserDefaults(suiteName:suite));defer{d.removePersistentDomain(forName:suite)}
        XCTAssertTrue(try Recorder.savedPlaces(d).isEmpty)
        let point=Point(sessionId:1,timestampMs:1000,latitude:1,longitude:2)
        let place=Place(name:"Synthetic",point:point,radius:50,privacy:2,reminder:0)
        d.set(try JSONEncoder().encode([place]),forKey:"places")
        XCTAssertEqual(try Recorder.savedPlaces(d).first?.privacy,2)
        let unreadable=Data("invalid synthetic settings".utf8)
        d.set(unreadable,forKey:"places")
        XCTAssertThrowsError(try Recorder.savedPlaces(d))
        XCTAssertEqual(d.data(forKey:"places"),unreadable)
        d.set("wrong type",forKey:"places");XCTAssertThrowsError(try Recorder.savedPlaces(d))
        var invalid=place;invalid.privacy=10
        d.set(try JSONEncoder().encode([invalid]),forKey:"places")
        XCTAssertThrowsError(try Recorder.savedPlaces(d))
    }

    func testDayExplorerSeeksGapsAndMeasuresConnectedVisitsOnly() async throws {
        let folder=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer {try? FileManager.default.removeItem(at:folder)}
        let db=RouteLog(url:folder.appendingPathComponent("synthetic.sqlite"))
        let base:Int64=1_100_000_000_000
        func p(_ t:Int64,_ lat:Double=12,_ s:Int64=1)->Point{
            Point(sessionId:s,timestampMs:base+t,latitude:lat,longitude:0)
        }
        let lab=Place(name:"Quartz",point:p(0),radius:20,privacy:0,reminder:0)
        let hidden=HomePlace(address:"Synthetic street",latitude:13,longitude:0).place
        try await db.append([p(-120_000_000_000),p(0),p(5000),p(10000,13),p(15000),p(85000),p(90000,12,2),p(95000,12,2)])
        let prior=try await db.recordedDate(before:Date(ms:base))
        XCTAssertEqual(prior?.ms,base-120_000_000_000)
        let r=try await db.readDay(.init(start:Date(ms:base),end:Date(ms:base+100000),title:"Synthetic"),places:[lab,hidden])
        XCTAssertEqual(r.samples,6);XCTAssertEqual(r.breaks,3);XCTAssertEqual(r.seconds,10)
        XCTAssertEqual(r.visits.count,1);XCTAssertEqual(r.visits.first?.episodes,4)
        XCTAssertEqual(r.visits.first?.seconds,10);XCTAssertEqual(r.activities["Stationary"],2)
        XCTAssertTrue(r.matches("quARtz"));XCTAssertTrue(r.matches("Stationary"));XCTAssertFalse(r.matches("home"));XCTAssertFalse(r.matches("Synthetic street"))
        var c=Calendar(identifier:.gregorian);c.timeZone=TimeZone(identifier:"America/Chicago")!
        for (month,day,hours) in [(3,10,23),(11,3,25)] {
            let d=c.date(from:.init(year:2024,month:month,day:day))!,w=ObservedDay.range(d,calendar:c)
            XCTAssertEqual(w.end.timeIntervalSince(w.start),Double(hours*3600))
        }
    }
    func testHomeIsDeviceLocalAndPrivacyUsesExistingRouteRules() throws {
        // Only the disposable CI simulator's keychain and fictional coordinates.
        try HomePlace.save(nil)
        defer {try? HomePlace.save(nil)}
        var home=HomePlace(address:"123 Synthetic Test Street",latitude:0,longitude:0)
        XCTAssertTrue(home.valid)
        XCTAssertEqual(home.privacy,1)
        try HomePlace.save(home)
        XCTAssertEqual(try HomePlace.load()?.address,home.address)
        let rows=[p(0,0),p(60,0.01)]
        let exported=try JSONEncoder().encode(RouteFile(rows,places:[home.place]))
        XCTAssertEqual(try RouteFile.read(exported).count,1)
        XCTAssertFalse(String(decoding:exported,as:UTF8.self).contains(home.address))
        var policy=RecordingFixPolicy()
        policy.start(session:p(0,0).timestampMs)
        _=try accepted(policy.decide(fix(0,0),authorization:.authorizedWhenInUse,
                                     accuracy:.fullAccuracy,interval:5,places:[home.place]))
        home.privacy=2;home.address="Edited Synthetic Street"
        try HomePlace.save(home)
        XCTAssertEqual(try HomePlace.load()?.privacy,2)
        guard case .privateZone=policy.decide(fix(1,0),authorization:.authorizedWhenInUse,
                                               accuracy:.fullAccuracy,interval:5,places:[home.place]) else {
            XCTFail("Explicit Do not record should block a home fix");return
        }
        home.latitude=91
        XCTAssertFalse(home.valid)
        XCTAssertThrowsError(try HomePlace.save(home))
        try HomePlace.save(nil)
        XCTAssertNil(try HomePlace.load())
    }

    func testMeasurementUnitsPresentSIWithoutChangingValues() {
        let defaults=UserDefaults(suiteName:"WaylogUnitsTests")!
        defer {defaults.removePersistentDomain(forName:"WaylogUnitsTests")}
        defaults.removePersistentDomain(forName:"WaylogUnitsTests")
        XCTAssertEqual(MeasurementUnits.selected(defaults),.metric)
        defaults.set("standard",forKey:"measurementUnits")
        XCTAssertEqual(MeasurementUnits.selected(defaults),.standard)
        XCTAssertEqual(MeasurementUnits.standard.distance(1609.344),"1.00 mi")
        XCTAssertEqual(MeasurementUnits.metric.distance(1609.344),"1.61 km")
        XCTAssertEqual(MeasurementUnits.standard.height(100),"328 ft")
        XCTAssertEqual(MeasurementUnits.standard.height(-10),"-33 ft")
        XCTAssertEqual(MeasurementUnits.metric.height(nil),"—")
        XCTAssertEqual(MeasurementUnits.standard.speed(26.8224),"60.0 mph")
        XCTAssertEqual(MeasurementUnits.metric.speed(26.8224),"96.6 km/h")
        defaults.set("invalid",forKey:"measurementUnits")
        XCTAssertEqual(MeasurementUnits.selected(defaults),.metric)
    }

    func testAppearanceResolvesSystemAndNeon() {
        XCTAssertNil(Appearance.system.scheme(neon:false))
        XCTAssertEqual(Appearance.light.scheme(neon:false),.light)
        XCTAssertEqual(Appearance.dark.scheme(neon:false),.dark)
        XCTAssertEqual(Appearance.flightDeck.scheme(neon:false),.dark)
        XCTAssertEqual(Appearance.flightDeck.title,"Flight Deck")
        XCTAssertEqual(Appearance(rawValue:"flightDeck"),.flightDeck)
        XCTAssertTrue(FlightDeckPalette.active(.flightDeck,neon:false))
        XCTAssertFalse(FlightDeckPalette.active(.flightDeck,neon:true))
        XCTAssertEqual(Appearance.light.scheme(neon:true),.dark)
        XCTAssertEqual(Appearance(rawValue:"dark"),.dark)
        XCTAssertNil(Appearance(rawValue:"invalid"))
    }

    @MainActor func testPedometerDoesNotStartOnLaunch() async {
        let recorder=Recorder()
        XCTAssertFalse(recorder.recording)
        XCTAssertNil(recorder.counter)
        // Exercise the real callback while stopped without requesting permissions.
        recorder.locationManager(recorder.manager,didUpdateLocations:[fix(0,0)])
        XCTAssertFalse(recorder.recording)
        XCTAssertNil(recorder.latest)
    }
    func p(_ t:Int64,_ lon:Double) -> Point {
        Point(sessionId:1,timestampMs:1700000000000+t*1000,latitude:0,longitude:lon)
    }
    private func fix(_ time: Int64,_ longitude: Double,accuracy: Double=5) -> CLLocation {
        CLLocation(coordinate:.init(latitude:0,longitude:longitude),altitude:0,
                   horizontalAccuracy:accuracy,verticalAccuracy:-1,timestamp:p(time,longitude).date)
    }
    private func accepted(_ decision: RecordingFixPolicy.Decision,file: StaticString=#filePath,line: UInt=#line) throws -> Point {
        guard case let .accepted(point,_) = decision else {
            XCTFail("Expected an accepted location",file:file,line:line)
            throw LogError.invalid
        }
        return point
    }
    func testDoNotRecordBetweenCadenceSamplesPreservesPrivacyGap() async throws {
        var policy=RecordingFixPolicy()
        let zone=Place(name:"Synthetic zone",point:p(1,0.0002),radius:5,privacy:2,reminder:0)
        policy.start(session:p(0,0).timestampMs)
        let first=try accepted(policy.decide(fix(0,0),authorization:.authorizedWhenInUse,
                                            accuracy:.fullAccuracy,interval:5,places:[zone]))
        // The one-second private fix used to be discarded by the cadence gate.
        guard case .privateZone=policy.decide(fix(1,0.0002),authorization:.authorizedWhenInUse,
                                              accuracy:.fullAccuracy,interval:5,places:[zone]) else {
            XCTFail("Do Not Record must precede cadence");return
        }
        guard case .privateZone=policy.decide(fix(2,0.0002),authorization:.authorizedWhenInUse,
                                              accuracy:.fullAccuracy,interval:5,places:[zone]) else {
            XCTFail("Remain paused inside zone");return
        }
        let second=try accepted(policy.decide(fix(3,0.0004),authorization:.authorizedWhenInUse,
                                             accuracy:.fullAccuracy,interval:5,places:[zone]))
        XCTAssertEqual(second.segmentStart,true)
        XCTAssertFalse(second.joins(first))
        guard case .ignored=policy.decide(fix(4,0.0005),authorization:.authorizedWhenInUse,
                                          accuracy:.fullAccuracy,interval:5,places:[zone]) else {
            XCTFail("Normal cadence should resume after exit");return
        }
        let third=try accepted(policy.decide(fix(8,0.0006),authorization:.authorizedWhenInUse,
                                            accuracy:.fullAccuracy,interval:5,places:[zone]))
        XCTAssertEqual(third.segmentStart,false)
        XCTAssertTrue(third.joins(second))

        let folder=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer {try? FileManager.default.removeItem(at:folder)}
        let db=RouteLog(url:folder.appendingPathComponent("test.sqlite"))
        try await db.append([first,second,third])
        let stored=try await db.load(.all)
        XCTAssertEqual(stored.map(\.timestampMs),[p(0,0).timestampMs,p(3,0).timestampMs,p(8,0).timestampMs])
        XCTAssertEqual(Analysis(stored).segments.count,2)
        let export=try await db.export(.all,places:[zone])
        let exported=try RouteFile.read(export)
        XCTAssertEqual(exported.map(\.timestampMs),stored.map(\.timestampMs))
        XCTAssertEqual(Analysis(exported).segments.count,2)
        XCTAssertFalse(String(decoding:export,as:UTF8.self).contains("Synthetic zone"))
    }

    func testRecordingPolicyRejectsStoppedStaleAndUnauthorizedCallbacks() throws {
        var policy=RecordingFixPolicy()
        func decide(_ fix: CLLocation,_ authorization: CLAuthorizationStatus = .authorizedWhenInUse,
                    _ accuracy: CLAccuracyAuthorization = .fullAccuracy) -> RecordingFixPolicy.Decision {
            policy.decide(fix,authorization:authorization,accuracy:accuracy,interval:5,places:[])
        }
        func ignored(_ decision: RecordingFixPolicy.Decision,file: StaticString=#filePath,line: UInt=#line) {
            guard case .ignored=decision else {XCTFail("Expected ignored fix",file:file,line:line);return}
        }
        ignored(decide(fix(0,0)))
        policy.start(session:p(10,0).timestampMs)
        ignored(decide(fix(9,0)))
        ignored(decide(fix(10,0,accuracy:-1)))
        _=try accepted(decide(fix(10,0)))
        ignored(decide(fix(10,0.1))) // duplicate
        ignored(decide(fix(8,0.1))) // stale
        ignored(decide(fix(11,0.1))) // under cadence
        guard case .notAuthorized=decide(fix(12,0),.authorizedWhenInUse,.reducedAccuracy) else {
            XCTFail("Loss of precise access must stop even before cadence");return
        }
        ignored(decide(fix(20,0))) // permission recovery is not consent to restart
        policy.start(session:p(20,0).timestampMs)
        XCTAssertEqual(try accepted(decide(fix(20,0),.authorizedAlways)).segmentStart,true)
        guard case .notAuthorized=decide(fix(21,0),.denied) else {
            XCTFail("Denied access must stop");return
        }
        ignored(decide(fix(30,0)))
        policy.start(session:p(30,0).timestampMs)
        guard case .notAuthorized=decide(fix(30,0),.restricted) else {
            XCTFail("Restricted access must stop");return
        }
        policy.start(session:p(40,0).timestampMs)
        guard case .notAuthorized=decide(fix(40,0),.notDetermined) else {
            XCTFail("Unknown authorization must stop");return
        }
        policy.start(session:p(50,0).timestampMs)
        _=try accepted(decide(fix(50,0)))
        policy.stop()
        ignored(decide(fix(60,0)))
    }

    func testGPSGaps() {
        XCTAssertTrue(p(5,0.001).joins(p(0,0)))
        XCTAssertFalse(p(31,0.001).joins(p(0,0)))
        XCTAssertFalse(p(5,90).joins(p(0,0)))
        XCTAssertTrue(p(5,-179.999).joins(p(0,179.999)))
        var next=p(125,0.01);next.intervalSeconds=60
        XCTAssertTrue(next.joins(p(0,0)))
    }
    func testSelectNearestPointAcrossDateLine() {
        let target=CLLocationCoordinate2D(latitude:0,longitude:179.9998)
        XCTAssertNil([Point]().nearest(to:target))
        XCTAssertEqual([p(0,179.98),p(5,-179.9999)].nearest(to:target),1)
    }
    func testSelectiveDeletionRejectsStaleAndPreservesOtherSession() async throws {
        let folder=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer {try? FileManager.default.removeItem(at:folder)}
        let db=RouteLog(url:folder.appendingPathComponent("test.sqlite"))
        let a=p(0,0),b=p(5,0.0001),c=p(10,0.0002)
        var other=b;other.sessionId=2;other.longitude=0.1
        try await db.append([a,b,c,other])
        let period=Period(start:b.date,end:c.date,title:"Slice")
        let stale=try await db.previewDeletion(period,session:1)
        try await db.append([p(15,0.0003)])
        do { _ = try await db.delete(stale);XCTFail("Stale preview accepted") }
        catch {}
        let preview=try await db.previewDeletion(period,session:1)
        XCTAssertEqual(preview.count,1)
        let count=try await db.delete(preview)
        XCTAssertEqual(count,1)
        let rows=try await db.load(.all)
        XCTAssertTrue(rows.contains(where:{$0.id==other.id}))
        XCTAssertFalse(rows.contains(where:{$0.id==b.id}))
        XCTAssertEqual(rows.first(where:{$0.id==c.id})?.breakBefore,true)
        let all=try await db.previewDeletion(.init(start:a.date,end:c.date,title:"Half-open"))
        XCTAssertEqual(all.count,2)
        _=try await db.delete(all)
        let after=try await db.load(.all)
        XCTAssertEqual(after.count,2)
        XCTAssertEqual(after.first?.id,c.id)
    }

    func testStoredExportPreservesLocalTimeAndPrivacyGap() async throws {
        let folder=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer {try? FileManager.default.removeItem(at:folder)}
        let db=RouteLog(url:folder.appendingPathComponent("test.sqlite"))
        var first=p(0,0)
        first.timestampLocal="2023-11-15T07:13:20+09:00"
        first.localSteps=10
        let stop=p(5,0.001)
        try await db.append([first,stop,p(10,0.002)])
        let home=Place(name:"Private",point:stop,radius:25,privacy:2,reminder:0)
        let json=try await db.export(.all,places:[home])
        let points=try RouteFile.read(json)
        XCTAssertEqual(points.map(\.timestampMs),[first.timestampMs,first.timestampMs+10000])
        XCTAssertEqual(points.first?.timestampLocal,first.timestampLocal)
        XCTAssertEqual(Analysis(points).segments.count,2)
        let text=String(decoding:json,as:UTF8.self)
        XCTAssertFalse(text.contains("localSteps"))
        XCTAssertFalse(text.contains("Private"))
    }
    func testPrivacyAndInteroperability() throws {
        var first=p(0,0);first.localSteps=32
        let home=Place(name:"Home",point:p(5,0.001),radius:25,privacy:1,reminder:0)
        let file=RouteFile([first,p(5,0.001),p(10,0.002)],places:[home])
        let json=try JSONEncoder().encode(file)
        let points=try RouteFile.read(json)
        XCTAssertEqual(points.count,2)
        XCTAssertEqual(points[1].breakBefore,true)
        XCTAssertFalse(points[1].joins(points[0]))
        XCTAssertFalse(String(decoding:json,as:UTF8.self).contains("localSteps"))
        XCTAssertNotNil(points.first?.timestampUtc)
        let url=try XCTUnwrap(Bundle(for:Self.self).url(forResource:"simulated-route",withExtension:"json"))
        let android=try RouteFile.read(Data(contentsOf:url))
        XCTAssertEqual(android.count,17)
        XCTAssertEqual(Analysis(android).distance,798,accuracy:5)
    }
    func testStorage() async throws {
        let folder=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer {try? FileManager.default.removeItem(at:folder)}
        let db=RouteLog(url:folder.appendingPathComponent("test.sqlite"))
        try await db.append([p(0,0),p(5,0.001),p(0,0)])
        let rows=try await db.load(.all)
        XCTAssertEqual(rows.count,2)
        let slice=try await db.load(.init(start:rows[0].date,end:rows[1].date,title:"One"))
        XCTAssertEqual(slice.count,1)
        try await db.erase()
        let empty=try await db.load(.all)
        XCTAssertTrue(empty.isEmpty)
    }
    func testModesGatesAndParking() {
        let points=[p(0,0),p(10,0.001),p(15,0.00105),p(20,0.00114),p(25,0.00122),p(30,0.0013),p(35,0.00138)]
        let report=Analysis(points)
        XCTAssertEqual(report.parking?.id,points[2].id)
        XCTAssertEqual(report.modes["Walking"],25)
        var a=p(0,0.0005),b=a;a.latitude=0.01;b.latitude = -0.01
        XCTAssertTrue(Gate(name:"Gate",a:a,b:b).crosses(points[0],points[1]))
        XCTAssertFalse(Gate(name:"Gate",a:a,b:b).crosses(points[1],points[2]))
    }
    func testEncryptedEnvelopeAndOfflineLayers() throws {
        let payload=Data("simulated track".utf8)
        let box=try Destination.encrypted(payload,pass:"test-only passphrase")
        XCTAssertEqual(box.prefix(8),Data("WAYLOG02".utf8))
        XCTAssertEqual(box.count,payload.count+52)
        XCTAssertNil(box.range(of:payload))
        XCTAssertFalse(Atlas.borders(1900).lines.isEmpty)
        XCTAssertTrue(Atlas.events(near:nil).contains{$0.year==1893})
    }
}

extension WaylogTests {
    func testOfflineReferenceUntimedGPXAndAccuracyRules() throws {
        let xml="<gpx><rte><rtept lat='0' lon='179'/><rtept lat='0' lon='-179'/></rte></gpx>"
        let coords=try ReferenceGPX.read(Data(xml.utf8))
        XCTAssertEqual(coords.count,2)
        XCTAssertThrowsError(try ReferenceGPX.read(Data(("<!DOCTYPE gpx>"+xml).utf8)))
        XCTAssertThrowsError(try ReferenceGPX.read(Data(xml.replacingOccurrences(of:"</gpx>",with:"<rte/></gpx>").utf8)))
        var r=try PlannedReference(coords,alerts:true)
        XCTAssertEqual(r.meters(.init(lat:0,lon:180)),0,accuracy:1)
        XCTAssertEqual(r.meters(.init(lat:0,lon:178)),111195,accuracy:5)
        var f=Point(sessionId:1,timestampMs:1000,latitude:0.003,longitude:179.5,accuracyMeters:5)
        XCTAssertFalse(r.sample(f,continuous:false))
        f.timestampMs+=6000;f.accuracyMeters=75;XCTAssertFalse(r.sample(f,continuous:true));XCTAssertNil(r.distance)
        f.timestampMs+=1000;f.accuracyMeters=5;XCTAssertFalse(r.sample(f,continuous:true))
        f.timestampMs+=6000;XCTAssertTrue(r.sample(f,continuous:true));XCTAssertFalse(r.sample(f,continuous:true))
    }
}
