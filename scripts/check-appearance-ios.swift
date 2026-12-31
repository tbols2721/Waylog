import AppKit
import Foundation

// The simulator screenshots are synthetic. Sample app surfaces outside the
// provider-dependent map, near the left edge of the header/footer.
guard CommandLine.arguments.count == 3 else { exit(2) }
let url=URL(fileURLWithPath:CommandLine.arguments[1])
guard let data=try? Data(contentsOf:url), let image=NSBitmapImageRep(data:data) else {
    fputs("Cannot read screenshot\n",stderr)
    exit(2)
}
let dark=CommandLine.arguments[2] == "dark"
let w:Double=Double(image.pixelsWide)
let h:Double=Double(image.pixelsHigh)
let upper=Array(stride(from:Int(h*0.075),to:Int(h*0.135),by:5))
let lower=Array(stride(from:Int(h*0.87),to:Int(h*0.93),by:5))
let columns=Array(stride(from:2,to:max(3,Int(w*0.028)),by:4))
var matching=0,total=0
for y in upper + lower {
    for x in columns {
        guard let color=image.colorAt(x:x,y:y)?.usingColorSpace(NSColorSpace.deviceRGB) else {continue}
        let level:CGFloat=(color.redComponent+color.greenComponent+color.blueComponent)/3
        if dark ? level < 0.35 : level > 0.8 { matching += 1 }
        total += 1
    }
}
let ratio=total > 0 ? Double(matching)/Double(total) : 0
print("\(CommandLine.arguments[2]) appearance surface: \(Int(100*ratio))% expected pixels")
exit(ratio >= 0.7 ? 0:1)
