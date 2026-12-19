// Decodes each PNG in list.tsv with Core Image's QR detector and compares the text. Exit 1 on a mismatch.
import CoreImage
import Foundation
let list = try! String(contentsOfFile: CommandLine.arguments[1], encoding: .utf8)
let det = CIDetector(ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh])!
var bad = 0
for line in list.split(separator: "\n") {
    let p = line.split(separator: "\t", maxSplits: 1).map(String.init)
    let img = CIImage(contentsOf: URL(fileURLWithPath: p[0]))!
    let got = (det.features(in: img).first as? CIQRCodeFeature)?.messageString
    if got == p[1] { print("ok   \(p[1])") } else { print("FAIL \(p[1]) -> \(got ?? "nothing read")"); bad += 1 }
}
exit(bad == 0 ? 0 : 1)
