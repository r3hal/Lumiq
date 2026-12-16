#!/usr/bin/env python3
"""Check project/data structure. This does NOT parse/type-check or build Swift."""
from pathlib import Path
import hashlib,json,plistlib,re,subprocess,sys,xml.etree.ElementTree as ET
from urllib.parse import unquote, urlsplit
import yaml
ROOT=Path(__file__).resolve().parents[1]
FIXTURES=ROOT/'scripts/fixtures'
def run(*args): return subprocess.check_output(args,cwd=ROOT,text=True)
subprocess.run([sys.executable,'scripts/generate_project.py','--check'],cwd=ROOT,check=True)
app=list((ROOT/'src/ios').rglob('*.swift'));tests=list((ROOT/'tests').glob('*.swift'))
declarations={}
pattern=r'^(?:(?:private|fileprivate|internal|public|final|indirect)\s+)*(?:struct|enum|class|actor|protocol|typealias)\s+(\w+)'
for p in app:
 for name in re.findall(pattern,p.read_text(),re.M):
  declarations.setdefault(name,[]).append(str(p.relative_to(ROOT)))
collisions={name:paths for name,paths in declarations.items() if len(paths)>1}
assert not collisions,f'Duplicate module-level type declarations: {collisions}'
json_paths=run('git','ls-files','--cached','--others','--exclude-standard','-z','--','*.json')
for path in filter(None,json_paths.split('\0')):
 p=ROOT/path
 if p.is_file(): json.loads(p.read_text())
for name in run('git','ls-files','-z','--','*.md').split('\0'):
    doc = ROOT / name
    if not name or not doc.is_file():
        continue
    for link in re.findall(r'\]\(([^\s()]+)\)', doc.read_text()):
        target = urlsplit(link)
        if target.scheme or target.netloc or not target.path:
            continue
        assert (doc.parent / unquote(target.path)).exists(), f'{name}: broken link {link}'
for p in list((ROOT/'src/ios/Resources').rglob('*.plist'))+list((ROOT/'src/ios/Resources').rglob('*.xcprivacy')):
 plistlib.loads(p.read_bytes())
for p in (ROOT/'Lumiq.xcodeproj').rglob('*.xcscheme'): ET.parse(p)
config=yaml.safe_load((ROOT/'codemagic.yaml').read_text())
for workflow in config['workflows'].values():
 for step in workflow.get('scripts',[]):
  subprocess.run(['bash','-n'],input=step['script'],text=True,check=True)
for p in (ROOT/'src/ios/Resources/Assets.xcassets').rglob('Contents.json'):
 for entry in json.loads(p.read_text()).get('images',[]):
  if entry.get('filename'):assert (p.parent/entry['filename']).is_file(),p
for p in app+tests:
 s=p.read_text();s=re.sub(r'/\*.*?\*/','',s,flags=re.S)
 s=re.sub(r'""".*?"""','""',s,flags=re.S)
 s=re.sub(r'(#+)"[\s\S]*?"\1','""',s)
 s=re.sub(r'"(?:\\.|[^"\\])*"','""',s,flags=re.S)
 s=re.sub(r'//[^\n]*','',s)
 stack=[];close={')':'(',']':'[','}':'{'}
 for c in s:
  if c in '([{':stack.append(c)
  elif c in close:assert stack and stack.pop()==close[c],(p,c)
 assert not stack,(p,stack)
def matches_manifest(ref, hashes):
 for path,expected in hashes.items():
  result=subprocess.run(['git','show',ref+':'+path],cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
  if result.returncode or hashlib.sha256(result.stdout).hexdigest()!=expected:return False
 return True
for filename, commit_key, hash_key in (
    ('baseline-22-sources.json', 'publishedCommit', 'originalSourceSHA256'),
    ('baseline-30-sources.json', 'commit', 'sha256'),
):
    manifest = json.loads((FIXTURES / filename).read_text())
    refs = (manifest['localSnapshotCommit'], manifest[commit_key])
    assert any(matches_manifest(ref, manifest[hash_key]) for ref in refs), f'{filename}: no commit matches the recorded source hashes'
run('git','diff','--check','HEAD')
count=sum(len(re.findall(r'func test\w+\(',p.read_text())) for p in tests)
assert count >= 749, f'Expected at least 749 XCTest functions, found {count}'
print('PASS: generated project files, unique Swift types, lexical delimiters, resource metadata, build scripts, Markdown links, original baseline hashes, and whitespace.')
print(f'REGISTERED: {count} XCTest functions. Native builds and XCTest run on macOS.')

cameraView=(ROOT/'src/ios/Camera/CameraView.swift').read_text()
assert 'monitorSmartShutter' not in cameraView and 'shouldCapture(' not in cameraView
assert 'Button(action: shoot)' in cameraView
assert len(re.findall(r'\bshoot\s*\(',cameraView))==1,'Unexpected programmatic shutter trigger'

controller=(ROOT/'src/ios/Camera/CameraController.swift').read_text()
ready_calls=re.findall(r'ShotReadiness\.permitsReady\((.*?)\), result\.state',controller,re.S)
assert ready_calls and all('framingInstruction' not in call for call in ready_calls)
guidance_call=re.search(r'let message = automaticGuidance\.update\((.*?)\n        #if',controller,re.S)
assert guidance_call and 'framingInstruction:' in guidance_call.group(1)

sony=(ROOT/'src/ios/Sony/SonyRemoteCamera.swift').read_text()
assert len(re.findall(r'monitorTask = Task \{',sony))==1
assert 'guard monitorTask == nil else { return }' in sony
assert 'refreshTask' not in sony and 'remoteSettings = [:]' not in sony
busy=re.search(r'var controlsBusy: Bool \{([^\n]+)',sony).group(1)
assert 'isRefreshingSettings' not in busy

assert 'automaticShotArmed = false' not in controller
assert 'framing.stop(reason:manualOverride' not in controller
assert 'evaluatedAt >= analysisManualZoomUntil' in controller
manual_replan=controller.split('private func replanAfterManualFraming()')[1].split('private func publishFraming()')[0]
assert 'tracker.reset()' not in manual_replan and 'subjectAutofocus.reset()' not in manual_replan
preview=(ROOT/'src/ios/Camera/CameraPreview.swift').read_text()
assert 'view.finishPinch()' in preview and 'onPinchEnd?()' in preview
assert re.search(r'onPinchEnd:\s*\{\s*camera.endManualZoom\(\)\s*\}',cameraView)
finish=controller.split('private func finishCapture(')[1]
assert 'self.replanAfterManualFraming()' in finish and 'self.wantsScan = true' in finish
assert 'framing.shotPlan?.sceneAnchor != true' in controller
print('PASS: manual motor grace/gesture-end/capture-resumption/scene-only integration guards (source checks, not device execution).')

assert 'result.sceneFrameVerified = framing.currentFrameVerified && framing.shotPlan?.sceneAnchor == true' in controller
guide=(ROOT/'src/ios/Camera/CameraGuidanceCard.swift').read_text()
assert 'reading.sceneFrameVerified,message.kind == .ready,reading.state == .ready,phase == .framed' in guide

tracked=run('git','ls-files').splitlines()
assert not any(path.startswith('LocalDeveloper/') or path.endswith('CloudComposition.local.json') for path in tracked)
cloud_files=list((ROOT/'src/ios/Cloud').glob('*.swift'))
cloud_text='\n'.join(p.read_text() for p in cloud_files)
assert 'x-goog-api-key' in cloud_text and '?key=' not in cloud_text
assert 'print(' not in cloud_text and 'Logger(' not in cloud_text
assert 'capturePhoto(' not in cloud_text and 'shoot(' not in cloud_text
assert 'streamGenerateContent' not in cloud_text and 'service.scan(capture)' not in controller
cloud_accept=controller.split('func applyCloudComposition(')[1].split('private func publishCloudCompositionStatus(')[0]
assert 'invalidateGuidanceResults(' not in cloud_accept
assert 'self.resultGate.invalidate(at:now)' in cloud_accept
assert 'framing.confirmCurrentFrame(eligible:!cloudRecovering && (' in controller
assert 'retaining:!cloudRecovering && (' in controller
retention=controller.split('let keepFramedSubject =')[1].split('let inferenceStarted =')[0]
assert '&& (cloudCompositionLock != nil || framing.shotPlan != nil && framing.phase.isPreparing' in retention
assert 'reacquisitionGrace:analysisSource == .iPhone && (cloudCompositionLock != nil || framing.shotPlan != nil || subjectAutofocus.identity != nil)' in controller
assert 'Cloud AI Scan (Experimental)' in cameraView
assert 'CloudComposition.local.json' not in (ROOT/'src/ios/Resources/Info.plist').read_text()
print('PASS: explicit experimental scan integration, tracked-secret exclusion, bounded HTTPS service and user-only shutter source guards.')

personal=config['workflows']['ios-cloud-personal']
assert 'artifacts' not in personal
assert all(key not in personal for key in ('triggering','publishing','cache'))
assert personal['environment']['groups']==['lumiq_cloud_personal']
assert 'GEMINI_API_KEY' not in personal['environment'].get('vars',{})
assert personal['environment']['vars']['GEMINI_MODEL']=='gemini-3.8-flash'
personal_scripts='\n'.join(step['script'] for step in personal['scripts'])
assert 'env -u GEMINI_API_KEY xcodebuild' in personal_scripts
assert 'python3 scripts/build_personal_cloud_ipa.py build' in personal_scripts
private_builder=(ROOT/'scripts/build_personal_cloud_ipa.py').read_text()
assert '"-configuration", "Debug"' in private_builder
assert 'SWIFT_ACTIVE_COMPILATION_CONDITIONS=DEBUG' not in private_builder
assert '"x-goog-api-key": configuration.api_key' in private_builder
assert 'public_environment()' in private_builder and 'NoRedirect' in private_builder
assert 'wait_for_download(output, sha)' in private_builder
assert 'CM_EXPORT_DIR' in private_builder and 'CM_TRIGGER_SOURCE' in private_builder
assert not re.search(r'(?i)(print|logger)\(.*(api_key|configuration\.json)',private_builder)
assert all('lumiq_cloud_personal' not in w.get('environment',{}).get('groups',[]) for n,w in config['workflows'].items() if n!='ios-cloud-personal')
print('PASS: private manual Debug workflow; app-scoped secret group; sanitized child environment; temporary SSH delivery with no artifact/publishing/cache paths.')
