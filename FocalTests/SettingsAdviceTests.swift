import XCTest
@testable import Focal

final class SettingsAdviceTests: XCTestCase {
    private let context = SettingsContext(
        intent:.motion,mode:"Manual",
        current:[.iso:"100",.shutter:"1/60",.aperture:"4.0",.compensation:"+0.0"],
        options:[
            (.iso,["AUTO","100","200","400","800","1600"]),
            (.shutter,["30\"","1\"","1/60","1/250","1/1000","1/4000"]),
            (.aperture,["2.8","4.0","5.6","8.0"]),
            (.compensation,["-1.0","-0.7","-0.3","+0.0","+0.3","+0.7","+1.0"]),
            (.whiteBalance,["Auto WB","Daylight","Shade"]),
        ])

    private func json(_ text:String) -> [String:Any] {
        (try? JSONSerialization.jsonObject(with:Data(text.utf8)) as? [String:Any]) ?? [:]
    }

    func testPicksOnlyAllowedValuesAndSkipsUnchanged() throws {
        let root = json(#"{"scene":"motion","settings":{"iso":"ISO 800","shutter":"1/1000s","aperture":"f/4","compensation":0.33,"white_balance":"Tungsten"},"mode":null,"why":"Freeze the runner"}"#)
        let advice = try XCTUnwrap(SettingsAdviceLogic.parse(root,context))
        let changes = Dictionary(uniqueKeysWithValues:advice.changes.map { ($0.setting,$0.to) })
        XCTAssertEqual(changes[.iso],"800")
        XCTAssertEqual(changes[.shutter],"1/1000")
        XCTAssertEqual(changes[.compensation],"+0.3")
        XCTAssertNil(changes[.aperture]) // already f/4
        XCTAssertNil(changes[.whiteBalance]) // not offered by this camera
        XCTAssertEqual(advice.scene,"motion")
        XCTAssertEqual(advice.why,"Freeze the runner")
        XCTAssertNil(advice.modeHint)
    }

    func testNeverInventsValues() {
        XCTAssertNil(SettingsAdviceLogic.match(.shutter,"1/8000",context.values(.shutter)!))
        XCTAssertNil(SettingsAdviceLogic.match(.aperture,"f/1.4",context.values(.aperture)!))
        XCTAssertNil(SettingsAdviceLogic.match(.compensation,"+3",context.values(.compensation)!))
        XCTAssertEqual(SettingsAdviceLogic.match(.compensation,NSNumber(value:1),context.values(.compensation)!),"+1.0")
        XCTAssertEqual(SettingsAdviceLogic.match(.iso,"auto",context.values(.iso)!),"AUTO")
    }

    func testModeHintOnlyWhenItChangesTheMode() throws {
        var program = context; program.mode = "Program Auto"; program.options = [(.iso,["100","400"])]; program.locked = [.shutter]
        let advice = try XCTUnwrap(SettingsAdviceLogic.parse(json(#"{"scene":"motion","settings":{},"mode":"s"}"#),program))
        XCTAssertEqual(advice.modeHint,"S")
        XCTAssertTrue(SettingsAdviceLogic.prompt(program).contains("cannot be changed in the current mode: shutter"))
        let same = try XCTUnwrap(SettingsAdviceLogic.parse(json(#"{"settings":{},"mode":"M"}"#),context))
        XCTAssertNil(same.modeHint)
        XCTAssertTrue(same.isEmpty)
        XCTAssertNil(SettingsAdviceLogic.parse(json(#"{"subject":"x"}"#),context))
    }

    func testModelAnswerCarriesAdvice() throws {
        let request = AIShotRequest(jpeg:Data(),aspect:1.5,zoom:1,minimumZoom:1,maximumZoom:4,zoomsByHand:true,settings:context)
        let text = #"{"subject":"cyclist","tip":"Pan with the rider","technique":"rule of thirds","box_2d":[100,100,900,900],"confidence":0.8,"scene":"motion","settings":{"shutter":"1/1000"},"mode":null,"why":"Freeze the wheels"}"#
        let suggestion = try AIShotService.parseModelJSON(text,request:request,provider:"gemini")
        XCTAssertEqual(suggestion.advice?.changes.map(\.to),["1/1000"])
        XCTAssertTrue(AIShotService.prompt(request).contains("Also recommend camera settings"))
        XCTAssertTrue(AIShotService.prompt(request).contains("zooms by hand"))
        let phone = AIShotRequest(jpeg:Data(),aspect:0.75,zoom:1,minimumZoom:1,maximumZoom:6)
        XCTAssertNil(try AIShotService.parseModelJSON(text,request:phone,provider:"gemini").advice)
        XCTAssertFalse(AIShotService.prompt(phone).contains("Also recommend camera settings"))
    }

    func testSonyContextUsesTheCamerasCurrentChoices() throws {
        var remote = SonyRemoteSnapshot()
        remote.methods = ["setIsoSpeedRate","setWhiteBalance","setExposureCompensation"]
        remote.availabilityKnown = true
        remote.settings[.iso] = SonyRemoteSettingState(current:.text("100"),choices:[.text("100"),.text("800")])
        remote.settings[.whiteBalance] = SonyRemoteSettingState(current:.whiteBalance(mode:"Auto WB",temperature:nil),
            choices:[.whiteBalance(mode:"Auto WB",temperature:nil),.whiteBalance(mode:"Color Temperature",temperature:5500),.whiteBalance(mode:"Shade",temperature:nil)])
        remote.settings[.compensation] = SonyRemoteSettingState(current:.compensation(index:0,step:1),choices:(-3...3).map { .compensation(index:$0,step:1) })
        remote.telemetry.mode = "Program Auto"
        let c = try XCTUnwrap(SonyAdvice.context(remote:remote,pending:[],intent:.portrait))
        XCTAssertEqual(c.values(.iso),["100","800"])
        XCTAssertEqual(c.values(.whiteBalance),["Auto WB","Shade"])
        XCTAssertEqual(c.values(.compensation)?[5],"+0.7")
        XCTAssertTrue(c.locked.contains(.aperture) && c.locked.contains(.shutter))
        let changes = try XCTUnwrap(SettingsAdviceLogic.parse(json(#"{"settings":{"iso":"800","compensation":"+0.7"}}"#),c)).changes
        XCTAssertEqual(SonyAdvice.value(remote:remote,change:changes[0]),.text("800"))
        XCTAssertEqual(SonyAdvice.value(remote:remote,change:changes[1]),.compensation(index:2,step:1))
        XCTAssertNil(SonyAdvice.context(remote:remote,pending:[.iso],intent:.auto)?.values(.iso))
        XCTAssertNil(SonyAdvice.context(remote:SonyRemoteSnapshot(),pending:[],intent:.auto))
    }

    func testDisplay() {
        XCTAssertEqual(SettingsAdviceLogic.display(.shutter,"30\""),"30 s")
        XCTAssertEqual(SettingsAdviceLogic.display(.aperture,"2.8"),"f/2.8")
        XCTAssertEqual(SettingsAdviceLogic.evToken(-0.01),"+0.0")
    }
}
