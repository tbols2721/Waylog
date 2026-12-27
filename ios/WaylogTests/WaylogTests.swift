import XCTest
import CoreLocation
import CryptoKit
@testable import Waylog

final class WaylogTests:XCTestCase {
    func p(_ t:Int64,_ lon:Double) -> Point {
        Point(sessionId:1,timestampMs:1700000000000+t*1000,latitude:0,longitude:lon)
    }
    func testGPSGaps() {
        XCTAssertTrue(p(5,0.001).joins(p(0,0)))
        XCTAssertFalse(p(31,0.001).joins(p(0,0)))
        XCTAssertFalse(p(5,90).joins(p(0,0)))
        XCTAssertTrue(p(5,-179.999).joins(p(0,179.999)))
        var next=p(125,0.01);next.intervalSeconds=60
        XCTAssertTrue(next.joins(p(0,0)))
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
