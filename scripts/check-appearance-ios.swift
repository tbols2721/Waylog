import AppKit

// The simulator screenshots are synthetic. The outer strip of the header
// and footer has app background, independent of Apple map tile availability.
guard CommandLine.arguments.count == 3,
      let image=NSBitmapImageRep(contentsOfFile:CommandLine.arguments[1]) else {
    fputs("Cannot read screenshot\n",stderr); exit(2)
}
let dark=CommandLine.arguments[2] == "dark"
let w=image.pixelsWide,h=image.pixelsHigh
var matching=0,total=0
for y in Array(stride(from:Int(Double(h)*0.075),to:Int(Double(h)*0.135),by:5)) +
         Array(stride(from:Int(Double(h)*0.87),to:Int(Double(h)*0.93),by:5)) {
    for x in stride(from:2,to:max(3,Int(Double(w)*0.028)),by:4) {
        guard let color=image.colorAt(x:x,y:y)?.usingColorSpace(.deviceRGB) else {continue}
        let level=(color.redComponent+color.greenComponent+color.blueComponent)/3
        if dark ? level < 0.35 : level > 0.8 { matching += 1 }
        total += 1
    }
}
let ratio=total > 0 ? Double(matching)/Double(total) : 0
print("\(CommandLine.arguments[2]) appearance surface: \(Int(100*ratio))% expected pixels")
exit(ratio >= 0.7 ? 0:1)
