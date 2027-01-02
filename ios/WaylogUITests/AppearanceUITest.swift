import XCTest
import CoreLocation

final class AppearanceUITest: XCTestCase {
    func testHelpSearchAndBackWithoutTracking() {
        continueAfterFailure=false
        let app=XCUIApplication()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName","UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let settings=app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout:10))
        settings.tap()
        let changes=app.buttons["What's new"]
        XCTAssertTrue(changes.waitForExistence(timeout:10))
        for _ in 0..<5 where !changes.isHittable { app.swipeUp() }
        XCTAssertTrue(changes.isHittable)
        changes.tap()
        let whatsNew=app.navigationBars["What's new"]
        XCTAssertTrue(whatsNew.waitForExistence(timeout:10))
        XCTAssertTrue(app.staticTexts["Changes in this iPhone build. Works offline. Dates record changes, not the publication time."].exists)
        whatsNew.buttons.firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout:10))
        let help=app.buttons["Help & guide"]
        for _ in 0..<5 where !help.isHittable { app.swipeDown() }
        XCTAssertTrue(help.isHittable)
        help.tap()
        let input=app.textFields["helpQuery"]
        XCTAssertTrue(input.waitForExistence(timeout:10))
        input.tap();input.typeText("home export")
        // Dismiss keyboard through the list drag; preserve typed query.
        app.swipeUp()
        let privacy=app.buttons["help.privacy"]
        for _ in 0..<5 where !privacy.isHittable { app.swipeUp() }
        XCTAssertTrue(privacy.isHittable)
        privacy.tap()
        XCTAssertTrue(app.navigationBars["Private zones and Home"].waitForExistence(timeout:10))
        app.navigationBars["Private zones and Home"].buttons.firstMatch.tap()
        // The real XXXL failure hierarchy showed the Guide and its filtered
        // places/privacy/viewer cells. SwiftUI retains list position, so its
        // virtualized search row is offscreen until the user scrolls back.
        let guide=app.navigationBars["Help & guide"]
        XCTAssertTrue(guide.waitForExistence(timeout:10))
        XCTAssertTrue(privacy.exists)
        for _ in 0..<6 where !input.isHittable { app.swipeDown() }
        XCTAssertTrue(input.isHittable)
        XCTAssertEqual(input.value as? String,"home export")
        guide.buttons.firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout:10))
        app.buttons["Done"].tap()
        XCTAssertTrue(settings.waitForExistence(timeout:10))
        let controls=app.buttons["Tracking controls"]
        XCTAssertTrue(controls.isHittable)
        controls.tap()
        XCTAssertTrue(app.buttons["Start tracking"].isHittable)
        XCTAssertFalse(app.buttons["Stop tracking"].exists)
    }


    func testRecordingProfileReuseDoesNotStartGPS() {
        continueAfterFailure=false
        let app=XCUIApplication()
        func tap(_ element:XCUIElement) {
            for _ in 0..<5 where !element.isHittable {app.swipeUp()}
            XCTAssertTrue(element.isHittable)
            element.tap()
        }
        func profiles() {
            let settings=app.buttons["Settings"]
            XCTAssertTrue(settings.waitForExistence(timeout:10));settings.tap()
            tap(app.buttons["Recording profiles"])
        }
        app.launch()
        profiles()
        let drive=app.buttons["profile.use.Driving"]
        XCTAssertTrue(drive.waitForExistence(timeout:10))
        let expected=drive.label
        tap(drive)
        tap(app.buttons["profile.save.Walking"])
        XCTAssertEqual(app.buttons["profile.use.Walking"].label,expected)
        app.terminate();app.launch()
        XCTAssertTrue(app.buttons["Start tracking"].waitForExistence(timeout:10))
        profiles()
        XCTAssertEqual(app.buttons["profile.use.Walking"].label,expected)
        tap(app.buttons["profile.use.Walking"])
        app.terminate();app.launch()
        XCTAssertTrue(app.buttons["Start tracking"].waitForExistence(timeout:10))
        XCTAssertFalse(app.buttons["Stop tracking"].exists)
        app.buttons["Settings"].tap()
        tap(app.buttons["Use five seconds"])
    }

    func testDayExplorerWorksWithoutRecording() {
        continueAfterFailure=false
        let app=XCUIApplication();app.launch()
        app.buttons["Explore"].tap()
        let entry=app.buttons["Day explorer"]
        XCTAssertTrue(entry.waitForExistence(timeout:8))
        if !entry.isHittable {app.swipeUp()}
        entry.tap()
        // SwiftUI exposes its compact date picker as a button on some iOS releases.
        func element(_ id:String)->XCUIElement {app.descendants(matching:.any).matching(identifier:id).firstMatch}
        XCTAssertTrue(element("dayExplorerCalendar").waitForExistence(timeout:10))
        let input=app.textFields["dayExplorerQuery"];XCTAssertTrue(input.waitForExistence(timeout:10));input.tap()
        input.typeText("Quartz\n")
        XCTAssertTrue(app.navigationBars["Matching days"].waitForExistence(timeout:8))
        let status=element("dayExplorerResultStatus")
        XCTAssertTrue(status.waitForExistence(timeout:12));XCTAssertTrue(status.label.contains("recorded days checked."))
        element("dayExplorerResultsDone").tap()
        XCTAssertTrue(app.staticTexts["selectedHistoryDay"].waitForExistence(timeout:8))
    }

    func testHomeAddressCanBeSavedEditedAndRemoved() {
        continueAfterFailure=false
        let app=XCUIApplication()
        app.launch()
        func openHome() {
            let explore=app.buttons["Explore"]
            XCTAssertTrue(explore.waitForExistence(timeout:10))
            explore.tap()
            let home=app.buttons["Home"]
            XCTAssertTrue(home.waitForExistence(timeout:10))
            home.tap()
        }
        func field(_ key:String)->XCUIElement {
            let item=app.textFields[key]
            XCTAssertTrue(item.waitForExistence(timeout:10))
            return item
        }
        func save() {
            let button=app.buttons["Save Home"]
            for _ in 0..<4 where !button.isHittable {app.swipeUp()}
            XCTAssertTrue(button.isHittable)
            button.tap()
            let done=app.buttons["Done"]
            if done.waitForExistence(timeout:5) {done.tap()}
        }
        openHome()
        let address=field("homeAddress")
        address.tap();address.typeText("123 Synthetic Test Street")
        let lat=field("homeLatitude")
        lat.tap();lat.typeText("41.882")
        let lon=field("homeLongitude")
        lon.tap();lon.typeText("-87.000")
        save()
        app.terminate();app.launch()
        openHome()
        XCTAssertEqual(field("homeAddress").value as? String,"123 Synthetic Test Street")
        XCTAssertEqual(field("homeLatitude").value as? String,"41.882")
        let editable=field("homeAddress")
        editable.tap();editable.typeText(" B")
        save()
        app.terminate();app.launch()
        openHome()
        XCTAssertEqual(field("homeAddress").value as? String,"123 Synthetic Test Street B")
        let remove=app.buttons["Remove Home"]
        for _ in 0..<4 where !remove.isHittable {app.swipeUp()}
        XCTAssertTrue(remove.isHittable)
        remove.tap()
        let confirm=app.sheets.buttons["Remove Home"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout:5))
        confirm.tap()
        let done=app.buttons["Done"]
        if done.waitForExistence(timeout:5) {done.tap()}
        openHome()
        XCTAssertEqual(field("homeAddress").value as? String,"Street address (optional)")
    }

    func testMeasurementChoiceSurvivesRelaunch() {
        let app=XCUIApplication()
        app.launch()
        func settings() {
            XCTAssertTrue(app.buttons["Settings"].waitForExistence(timeout:10))
            app.buttons["Settings"].tap()
        }
        func choice(_ label:String)->XCUIElement {
            app.descendants(matching:.any).matching(identifier:label).firstMatch
        }
        settings()
        let standard=choice("Standard (mi, mph, ft)")
        XCTAssertTrue(standard.waitForExistence(timeout:10))
        standard.tap()
        XCTAssertEqual(app.staticTexts["measurementUnitsValue"].label,"Standard (mi, mph, ft)")
        app.buttons["Done"].tap()
        app.terminate()
        app.launch()
        settings()
        let selected=choice("Standard (mi, mph, ft)")
        XCTAssertTrue(selected.waitForExistence(timeout:10))
        XCTAssertEqual(app.staticTexts["measurementUnitsValue"].label,"Standard (mi, mph, ft)")
        // Selecting metric again restores the existing default.
        let metric=choice("Metric (km, km/h, m)")
        XCTAssertTrue(metric.waitForExistence(timeout:10))
        metric.tap()
        XCTAssertEqual(app.staticTexts["measurementUnitsValue"].label,"Metric (km, km/h, m)")
        app.buttons["Done"].tap()
    }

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
            for _ in 0..<4 where !choice.isHittable { app.swipeUp() }
            XCTAssertTrue(choice.isHittable); choice.tap()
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
        choose("Flight Deck")
        assertAppearance("Flight Deck")
        let preview=XCTAttachment(screenshot:app.screenshot());preview.name="iPhone Flight Deck";preview.lifetime = .keepAlways;add(preview)
        app.terminate();app.launch();assertAppearance("Flight Deck")
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName","UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch();assertAppearance("Flight Deck")
        let large=XCTAttachment(screenshot:app.screenshot());large.name="iPhone Flight Deck large text";large.lifetime = .keepAlways;add(large)
        XCTAssertTrue(app.buttons["Explore"].isHittable)
        let controls=app.buttons["Tracking controls"]
        XCTAssertTrue(controls.isHittable);controls.tap()
        XCTAssertTrue(app.buttons["Start tracking"].isHittable)
        XCTAssertTrue(app.buttons["Data"].isHittable)
        let lower=XCTAttachment(screenshot:app.screenshot());lower.name="iPhone Flight Deck large text actions";lower.lifetime = .keepAlways;add(lower)
        app.buttons["Map and navigation"].tap()
        XCTAssertTrue(app.buttons["Settings"].isHittable)
        choose("Light");assertAppearance("Light")
        app.terminate();app.launchArguments=[];app.launch()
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
