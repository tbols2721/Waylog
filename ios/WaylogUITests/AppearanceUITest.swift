import XCTest
import CoreLocation

final class AppearanceUITest: XCTestCase {
    func testAppearanceChoiceSurvivesRelaunch() {
        continueAfterFailure=false
        let app=XCUIApplication()
        app.launch()

        func assertAppearance(_ expected:String) {
            let title=app.descendants(matching:.any).matching(identifier:"waylogTitle").firstMatch
            XCTAssertTrue(title.waitForExistence(timeout:10))
            let predicate=NSPredicate(format:"value == %@",expected)
            expectation(for:predicate,evaluatedWith:title)
            waitForExpectations(timeout:10)
        }

        func choose(_ option:String) {
            let settings=app.buttons["Settings"]
            XCTAssertTrue(settings.waitForExistence(timeout:10))
            settings.tap()
            let choice=app.descendants(matching:.any).matching(identifier:option).firstMatch
            XCTAssertTrue(choice.waitForExistence(timeout:10))
            choice.tap()
            let done=app.buttons["Done"]
            if done.exists { done.tap() }
        }

        // CI sets the simulator to Light before launch. No recording is started.
        choose("System")
        assertAppearance("Light")
        choose("Dark")
        assertAppearance("Dark")
        app.terminate()
        app.launch()
        assertAppearance("Dark")
        choose("Light")
        assertAppearance("Light")
        choose("System")
        assertAppearance("Light")
    }

    func testBackgroundSamplesPersistWithoutRestartingAfterTermination() throws {
        continueAfterFailure=false
        let app=XCUIApplication()
        let device=XCUIDevice.shared
        func inject(_ longitude:Double) {
            device.location=XCUILocation(location:CLLocation(latitude:35,longitude:longitude))
        }
        defer {device.location=nil}
        func waitSeconds(_ s:TimeInterval) {Thread.sleep(forTimeInterval:s)}
        func count()->Int {Int(app.staticTexts["waylogMetric-GPS points"].firstMatch.label) ?? -1}
        app.launch()
        let start=app.buttons["Start tracking"], stop=app.buttons["Stop tracking"]
        XCTAssertTrue(start.waitForExistence(timeout:10))
        start.tap()
        let allow=XCUIApplication(bundleIdentifier:"com.apple.springboard").buttons["Allow While Using App"]
        if allow.waitForExistence(timeout:5) {allow.tap()}
        XCTAssertTrue(stop.waitForExistence(timeout:10))
        inject(-97.01)
        XCTAssertTrue(app.staticTexts["waylogMetric-GPS points"].firstMatch.waitForExistence(timeout:20))
        let initial=count()
        XCTAssertGreaterThan(initial,0)
        device.press(.home)
        XCTAssertTrue(app.wait(for:.runningBackground,timeout:10))
        waitSeconds(6);inject(-97.02);waitSeconds(6)
        app.activate()
        XCTAssertTrue(stop.waitForExistence(timeout:10))
        let returned=count()
        XCTAssertGreaterThan(returned,initial)
        device.press(.home)
        XCTAssertTrue(app.wait(for:.runningBackground,timeout:10))
        waitSeconds(6);inject(-97.03);waitSeconds(6)
        // Terminate before returning to the foreground. A queued live callback
        // on foregrounding cannot masquerade as a background database write.
        app.terminate()
        app.launch()
        XCTAssertTrue(start.waitForExistence(timeout:10))
        XCTAssertTrue(app.staticTexts["waylogMetric-GPS points"].firstMatch.waitForExistence(timeout:10))
        let saved=count()
        XCTAssertGreaterThan(saved,returned)
        inject(-97.04);waitSeconds(7)
        XCTAssertTrue(start.exists)
        XCTAssertEqual(count(),saved)
    }
}
