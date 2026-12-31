import XCTest

final class AppearanceUITest: XCTestCase {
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
}
