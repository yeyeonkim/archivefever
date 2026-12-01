import AVFoundation
import CoreImage
import Foundation

final class Frames: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate {
    let context = CIContext()
    var last = 0.0
    func captureOutput(_ output: AVCaptureOutput, didOutput buffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        let time = ProcessInfo.processInfo.systemUptime
        guard time - last >= 0.09, let pixels = CMSampleBufferGetImageBuffer(buffer) else { return }
        last = time
        let image = CIImage(cvPixelBuffer: pixels)
        let size = image.extent
        let w = min(size.width, size.height * 272 / 369)
        let h = min(size.height, size.width * 369 / 272)
        let crop = CGRect(x: size.midX-w/2, y: size.midY-h/2, width: w, height: h).integral
        guard let data = context.jpegRepresentation(of: image.cropped(to: crop),
                colorSpace: CGColorSpaceCreateDeviceRGB(), options: [:]) else { return }
        let out = FileHandle.standardOutput
        out.write(Data("Content-Length: \(data.count)\r\n\r\n".utf8))
        out.write(data)
        out.write(Data("\r\n".utf8))
    }
}

let session = AVCaptureSession()
let frames = Frames()
func start() {
    guard let device = AVCaptureDevice.default(for: .video),
          let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) else { exit(1) }
    session.addInput(input)
    if session.canSetSessionPreset(.hd1280x720) { session.sessionPreset = .hd1280x720 }
    let output = AVCaptureVideoDataOutput()
    output.alwaysDiscardsLateVideoFrames = true
    output.setSampleBufferDelegate(frames, queue: DispatchQueue(label: "camera.frames"))
    guard session.canAddOutput(output) else { exit(1) }
    session.addOutput(output)
    session.startRunning()
}
AVCaptureDevice.requestAccess(for: .video) { allowed in
    guard allowed else { exit(1) }
    DispatchQueue.global().async { start() }
}
RunLoop.main.run()
