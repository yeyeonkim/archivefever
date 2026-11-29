ObjC.import('Vision');

function run(args) {
    const request = $.VNRecognizeTextRequest.alloc.init;
    request.recognitionLevel = $.VNRequestTextRecognitionLevelAccurate;
    request.recognitionLanguages = ['ko-KR', 'en-US'];
    request.usesLanguageCorrection = true;
    const url = $.NSURL.fileURLWithPath(args[0]);
    const handler = $.VNImageRequestHandler.alloc.initWithURLOptions(url, $({}));
    const error = Ref();
    if (!handler.performRequestsError($.NSArray.arrayWithObject(request), error)) {
        throw Error(ObjC.unwrap(error[0].localizedDescription));
    }
    const lines = [];
    const results = request.results;
    for (let i = 0; i < results.count; ++i) {
        const candidates = results.objectAtIndex(i).topCandidates(1);
        if (!candidates.count) continue;
        const box = results.objectAtIndex(i).boundingBox;
        lines.push([box.origin.x, 1-box.origin.y-box.size.height,
                    box.size.width, box.size.height, ObjC.unwrap(candidates.firstObject.string)]);
    }
    return JSON.stringify(lines);
}
