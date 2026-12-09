#!/usr/bin/env python3
"""Run the production Foundation framing logic and selected tests on Linux."""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
IOS = ROOT / 'src/ios'
TESTS = ROOT / 'tests'


def declaration(path, name):
    text = (IOS / path).read_text()
    match = re.search(r'^(?:struct|enum) ' + re.escape(name) + r'\b', text, re.M)
    if not match:
        raise ValueError(f'{path}: cannot find {name}')
    return text[match.start():declaration_end(text, match.start())]


def declaration_end(text, start):
    brace = text.index('{', start)
    depth = 1
    end = brace + 1
    while depth:
        if text[end] == '{':
            depth += 1
        elif text[end] == '}':
            depth -= 1
        end += 1
    return end


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--swift', default='swift')
args = parser.parse_args()

with tempfile.TemporaryDirectory(prefix='lumiq-framing-') as directory:
    work = Path(directory)
    app = work / 'Sources/Lumiq'
    tests = work / 'Tests/LumiqTests'
    app.mkdir(parents=True)
    tests.mkdir(parents=True)
    (work / 'Package.swift').write_text('''// swift-tools-version: 5.9
import PackageDescription
let package = Package(name:"LumiqFraming", products:[.library(name:"Lumiq", targets:["Lumiq"])], targets:[
    .target(name:"Lumiq"), .testTarget(name:"LumiqTests", dependencies:["Lumiq"])
])
''')

    for folder, sources in {
        'Composition': [
            'CompositionEngine', 'FramingPlanner', 'AutomaticShotPlan', 'PreviewProjection',
            'CompositionLibrary', 'FramingProgress', 'ManualZoomGrace', 'OutdoorCompositionPlanner',
            'AutomaticGuidance', 'CompositionAssessment', 'GuidanceTimingAccumulator',
            'IntentCompositionSearch', 'PetFramingStyle', 'PhotographicReasoner', 'PhotographyIntent',
            'RecommendationMemory', 'SceneCompositionEvidence', 'SceneCompositionPlanner',
            'ShotReadiness', 'SubjectIdentity', 'SubjectSelection', 'TargetRectangleGeometry',
            'TargetRectangleSearch', 'FramingTrace',
        ],
        'Camera': ['ShotCaptureSession', 'CameraTelemetry', 'CameraControls', 'PhotoCapturePolicy', 'SubjectAutofocus'],
        'Cloud': ['CloudComposition', 'GeminiCloudCompositionService', 'CloudCompositionProxyService'],
    }.items():
        for name in sources:
            shutil.copyfile(IOS / folder / f'{name}.swift', app / f'{name}.swift')

    # Keep only the declarations that do not need Apple image or UI frameworks.
    observations = (IOS / 'Composition/GuidanceObservation.swift').read_text()
    (app / 'GuidanceObservation.swift').write_text(observations.split('#if DEBUG || LUMIQ_EVALUATION')[0])
    for name in ['CameraGuideState', 'CameraViewportLayout', 'GuidancePresentationStabilizer']:
        (app / f'{name}.swift').write_text('import Foundation\n' + declaration('Camera/CameraGuidanceCard.swift', name))
    (app / 'PhotoAspect.swift').write_text('import Foundation\n' + declaration('App/CameraSettings.swift', 'PhotoAspect'))
    preview = (IOS / 'Composition/PreviewFramePolicy.swift').read_text()
    thermal_start = preview.index('    static func thermalInterval(')
    thermal_end = preview.index('\n}\n', thermal_start)
    (app / 'PreviewFramePolicy.swift').write_text(preview[:thermal_start] + preview[thermal_end:])
    measurements = (IOS / 'Composition/PhotoMeasurements.swift').read_text()
    measurements = measurements[measurements.index('struct PhotoMeasurements'):measurements.index('    static func from(buffer:')]
    (app / 'PhotoMeasurements.swift').write_text('import Foundation\n' + measurements + '}\n')

    for name in [
        'CloudCompositionTests', 'CloudProxyTests', 'PhotoCapturePolicyTests',
        'PersonFramingRegressionTests', 'ContinuousFramingRecoveryTests', 'LumiqIntegrationTests',
        'SubjectAutofocusTests', 'ShotCaptureSessionTests', 'OutdoorGuidanceTests', 'PreviewFramePolicyTests',
        'FramingVideoRegressionTests', 'FramingProgressionTests', 'FramingPlannerTests',
        'TargetRectangleDirectorTests', 'SceneCompositionPlannerTests', 'AutomaticShotFramingTests',
        'Intelligence30Tests',
    ]:
        shutil.copyfile(TESTS / f'{name}.swift', tests / f'{name}.swift')

    design = (TESTS / 'CameraDesignStateTests.swift').read_text().split('\n@MainActor\n')[0]
    start = design.index('    func testTrackerConfiguresActualFeatureOptionsAndClearsPreviousSelection()')
    (tests / 'CameraDesignStateTests.swift').write_text(design[:start] + design[declaration_end(design, start):])

    native_types = ('UIImage', 'CameraSettings', 'PreviewAnalysisScheduler', 'AutoTune',
                    'Baseline', 'Evaluation', 'SonyEndpoint')
    for name in ['IntelligenceAcceptanceTests', 'Intelligence40Tests', 'GuidanceRefinementTests']:
        text = (TESTS / f'{name}.swift').read_text().split('#if DEBUG || LUMIQ_EVALUATION')[0]
        text = text.replace('import UIKit\n', '')
        rejected = []
        for match in re.finditer(r'    (?:private )?func \w+\(', text):
            start = match.start()
            end = declaration_end(text, start)
            if any(token in text[start:end] for token in native_types):
                rejected.append((start, end))
        for start, end in reversed(rejected):
            text = text[:start] + text[end:]
        (tests / f'{name}.swift').write_text(text.replace('    @MainActor\n', ''))

    env = os.environ.copy()
    env['SWIFTPM_MODULECACHE_OVERRIDE'] = str(work / 'module-cache')
    print('Running portable production framing tests', flush=True)
    result = subprocess.run([args.swift, 'test', '--package-path', str(work), '--jobs', '2'], env=env)
    raise SystemExit(result.returncode)
