#!/usr/bin/env python3
"""Run production Foundation framing logic on Linux. Does not build AVFoundation/SwiftUI.

Whole production algorithm files are copied unchanged. Supporting declarations
are sliced verbatim from their original Swift files to avoid Apple-only image
sampling dependencies. No fake camera implementation is used. --baseline REF
runs the same video regressions against the previous source snapshot.
"""
import argparse,os,re,shutil,subprocess,tempfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--swift',default='swift');p.add_argument('--baseline');args=p.parse_args()
def source(path):
 return subprocess.check_output(['git','show',f'{args.baseline}:{path}'],cwd=ROOT,text=True) if args.baseline else (ROOT/path).read_text()
def declaration(path,name):
 text=source(path); match=re.search(r'^(?:struct|enum) '+re.escape(name)+r'\b',text,re.M)
 if not match:raise ValueError(name)
 start=match.start();brace=text.index('{',start);depth=1;i=brace+1
 while depth:
  if text[i]=='{':depth+=1
  elif text[i]=='}':depth-=1
  i+=1
 return text[start:i]
work=Path(tempfile.mkdtemp(prefix='lumiq-framing-'));app=work/'Sources/Lumiq';tests=work/'Tests/LumiqTests';app.mkdir(parents=True);tests.mkdir(parents=True)
(work/'Package.swift').write_text('// swift-tools-version: 5.9\nimport PackageDescription\nlet package = Package(name:"LumiqFraming",products:[.library(name:"Lumiq",targets:["Lumiq"])],targets:[.target(name:"Lumiq"),.testTarget(name:"LumiqTests",dependencies:["Lumiq"])])\n')
if args.baseline:
 whole=['CompositionEngine','FramingPlanner','AutomaticShotPlan','PreviewProjection','CompositionLibrary','FramingProgress']
else:
 whole=['CompositionEngine','FramingPlanner','AutomaticShotPlan','PreviewProjection','CompositionLibrary','FramingProgress',
        'ManualZoomGrace','OutdoorCompositionPlanner','AutomaticGuidance','CompositionAssessment','GuidanceTimingAccumulator','IntentCompositionSearch','PetFramingStyle',
        'PhotographicReasoner','PhotographyIntent','RecommendationMemory','SceneCompositionEvidence','SceneCompositionPlanner',
        'ShotReadiness','SubjectIdentity','SubjectSelection','TargetRectangleGeometry','TargetRectangleSearch','GuidanceObservation','FramingTrace']
for name in whole:
 text=source(f'Lumiq/Composition/{name}.swift')
 if name=='GuidanceObservation':text=text.split('#if DEBUG || LUMIQ_EVALUATION')[0]
 (app/(name+'.swift')).write_text(text)
(app/'ShotCaptureSession.swift').write_text(source('Lumiq/Camera/ShotCaptureSession.swift'))
(app/'CameraTelemetry.swift').write_text(source('Lumiq/Camera/CameraTelemetry.swift'))
if not args.baseline:
 for name in ['CloudComposition','GeminiCloudCompositionService','CloudCompositionProxyService']:
  (app/(name+'.swift')).write_text(source('Lumiq/Cloud/'+name+'.swift'))
 shutil.copyfile(ROOT/'LumiqTests/CloudCompositionTests.swift',tests/'CloudCompositionTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/CloudProxyTests.swift',tests/'CloudProxyTests.swift')
 (app/'CameraControls.swift').write_text(source('Lumiq/Camera/CameraControls.swift'))
 (app/'PhotoCapturePolicy.swift').write_text(source('Lumiq/Camera/PhotoCapturePolicy.swift'))
 (app/'SubjectAutofocus.swift').write_text(source('Lumiq/Camera/SubjectAutofocus.swift'))
 (app/'CameraGuideState.swift').write_text('import Foundation\n'+declaration('Lumiq/Camera/CameraGuidanceCard.swift','CameraGuideState'))
 (app/'CameraViewportLayout.swift').write_text('import Foundation\n'+declaration('Lumiq/Camera/CameraGuidanceCard.swift','CameraViewportLayout'))
 (app/'GuidancePresentationStabilizer.swift').write_text('import Foundation\n'+declaration('Lumiq/Camera/CameraGuidanceCard.swift','GuidancePresentationStabilizer'))
 (app/'PhotoAspect.swift').write_text('import Foundation\n'+declaration('Lumiq/App/CameraSettings.swift','PhotoAspect'))
 design=source('LumiqTests/CameraDesignStateTests.swift').split('\n@MainActor\n')[0]
 start=design.index('    func testTrackerConfiguresActualFeatureOptionsAndClearsPreviousSelection()')
 brace=design.index('{',start);depth=1;end=brace+1
 while depth:
  if design[end]=='{':depth+=1
  elif design[end]=='}':depth-=1
  end+=1
 (tests/'CameraDesignStateTests.swift').write_text(design[:start]+design[end:])
 shutil.copyfile(ROOT/'LumiqTests/PhotoCapturePolicyTests.swift',tests/'PhotoCapturePolicyTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/PersonFramingRegressionTests.swift',tests/'PersonFramingRegressionTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/ContinuousFramingRecoveryTests.swift',tests/'ContinuousFramingRecoveryTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/LumiqIntegrationTests.swift',tests/'LumiqIntegrationTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/SubjectAutofocusTests.swift',tests/'SubjectAutofocusTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/ShotCaptureSessionTests.swift',tests/'ShotCaptureSessionTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/OutdoorGuidanceTests.swift',tests/'OutdoorGuidanceTests.swift')
 shutil.copyfile(ROOT/'LumiqTests/PreviewFramePolicyTests.swift',tests/'PreviewFramePolicyTests.swift')
 preview=source('Lumiq/Composition/PreviewFramePolicy.swift')
 thermal=preview.index('    static func thermalInterval(')
 end=preview.index('\n}\n',thermal)
 (app/'PreviewFramePolicy.swift').write_text(preview[:thermal]+preview[end:])
if not args.baseline:
 text=source('Lumiq/Composition/PhotoMeasurements.swift')
 text='import Foundation\n'+text[text.index('struct PhotoMeasurements'):text.index('    static func from(buffer:')]+"}\n"
 (app/'PhotoMeasurements.swift').write_text(text)
else:
 parts=['import Foundation']
 for path,names in {
  'Lumiq/Composition/SceneCompositionPlanner.swift':['CompositionOption','SceneCompositionPlan'],
  'Lumiq/Composition/CompositionAssessment.swift':['SubjectAnatomy'],
  'Lumiq/Composition/ShotReadiness.swift':['ShotDirectorState','CameraZoomObservation'],
  'Lumiq/Composition/SubjectIdentity.swift':['CompositionCue'],
  'Lumiq/Composition/GuidanceObservation.swift':['GuidanceObservationPolicy'],
 }.items():
  for name in names:parts.append(declaration(path,name))
 constant=re.search(r'    static let minimumImprovement = [0-9.]+',source('Lumiq/Composition/IntentCompositionSearch.swift')).group()
 parts.append('enum IntentCompositionSearch {\n'+constant+'\n}')
 (app/'SupportingDeclarations.swift').write_text('\n\n'.join(parts)+'\n')
for name in (['FramingVideoRegressionTests'] if args.baseline else ['FramingVideoRegressionTests','FramingProgressionTests','FramingPlannerTests','TargetRectangleDirectorTests','SceneCompositionPlannerTests']):
 shutil.copyfile(ROOT/'LumiqTests'/f'{name}.swift',tests/f'{name}.swift')
if not args.baseline:
 shutil.copyfile(ROOT/'LumiqTests/AutomaticShotFramingTests.swift',tests/'AutomaticShotFramingTests.swift')
if not args.baseline:
 shutil.copyfile(ROOT/'LumiqTests/Intelligence30Tests.swift',tests/'Intelligence30Tests.swift')
 for name in ['IntelligenceAcceptanceTests','Intelligence40Tests','GuidanceRefinementTests']:
  text=(ROOT/'LumiqTests'/f'{name}.swift').read_text().split('#if DEBUG || LUMIQ_EVALUATION')[0]
  text=text.replace('import UIKit\n','')
  rejected=[]
  for match in re.finditer(r'    (?:private )?func \w+\(',text):
   start=match.start();brace=text.index('{',start);depth=1;i=brace+1
   while depth:
    if text[i]=='{':depth+=1
    elif text[i]=='}':depth-=1
    i+=1
   body=text[start:i]
   if any(token in body for token in ['UIImage','CameraSettings','PreviewAnalysisScheduler','AutoTune','Baseline','Evaluation','SonyEndpoint']):rejected.append((start,i))
  for start,end in reversed(rejected):text=text[:start]+text[end:]
  text=text.replace('    @MainActor\n','')
  (tests/f'{name}.swift').write_text(text)
env=os.environ.copy();env['SWIFTPM_MODULECACHE_OVERRIDE']=str(work/'module-cache')
print(f'Production framing tests: {work}; baseline={args.baseline or "working tree"}',flush=True)
result=subprocess.run([args.swift,'test','--package-path',str(work),'--jobs','2'],env=env)
raise SystemExit(result.returncode)
