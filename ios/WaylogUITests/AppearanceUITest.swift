import XCTest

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
}
