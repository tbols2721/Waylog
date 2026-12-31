import XCTest

final class AppearanceUITest: XCTestCase {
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
