import XCTest
@testable import TvrdyCoreTests

fileprivate extension CoreTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__CoreTests = [
        ("testAccuracyAndStrength", testAccuracyAndStrength),
        ("testBookRoundTrip", testBookRoundTrip),
        ("testPerft", testPerft),
        ("testRealEngineAnalysis", testRealEngineAnalysis),
        ("testSanAndResult", testSanAndResult)
    ]
}
@available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
func __TvrdyCoreTests__allTests() -> [XCTestCaseEntry] {
    return [
        testCase(CoreTests.__allTests__CoreTests)
    ]
}