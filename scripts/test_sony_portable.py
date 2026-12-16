#!/usr/bin/env python3
"""Test production Sony protocol, settings, and capture policy with HTTP fixtures."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--swift', default='swift')
args = parser.parse_args()

with tempfile.TemporaryDirectory(prefix='lumiq-sony-') as directory:
    work = Path(directory)
    app = work / 'Sources/Lumiq'
    tests = work / 'Tests/LumiqTests'
    app.mkdir(parents=True)
    tests.mkdir(parents=True)
    (work / 'Package.swift').write_text('''// swift-tools-version: 5.9
import PackageDescription
let package = Package(name:"LumiqSony", products:[.library(name:"Lumiq", targets:["Lumiq"])], targets:[
    .target(name:"Lumiq"), .testTarget(name:"LumiqTests", dependencies:["Lumiq"])
])
''')
    for name in ['SonyProtocol', 'SonyAPIClient', 'SonyControlPolicy', 'SonyRemoteSettings',
                 'SonyFocusWorkflow', 'SonyDiagnostics', 'SonyRemoteSnapshot']:
        text = (ROOT / 'src/ios/Sony' / f'{name}.swift').read_text().replace('import ImageIO', 'import FoundationXML')
        (app / f'{name}.swift').write_text(text)
    shutil.copyfile(ROOT / 'src/ios/Camera/CameraTelemetry.swift', app / 'CameraTelemetry.swift')
    for name in ['SonyControlPolicyTests', 'SonyRemoteSettingsTests', 'SonyRemoteSnapshotTests']:
        shutil.copyfile(ROOT / 'tests' / f'{name}.swift', tests / f'{name}.swift')
    env = os.environ.copy()
    env['SWIFTPM_MODULECACHE_OVERRIDE'] = str(work / 'module-cache')
    print('Running portable Sony protocol tests', flush=True)
    result = subprocess.run([args.swift, 'test', '--package-path', str(work), '--jobs', '2'], env=env)
    raise SystemExit(result.returncode)
