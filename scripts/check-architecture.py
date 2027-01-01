#!/usr/bin/env python3
"""Keep configuration, persistence and layout independent of the live Android window host."""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1] / 'app/src/main/java/cn/paperfly/workbench'
errors = []
sources = {}
android_storage = {
    'android.content.Context', 'android.content.SharedPreferences', 'android.util.AtomicFile',
    'android.os.Handler', 'android.os.Looper',
}
pure_java = {
    'DiagnosticRedactor.java', 'FreeformGestureExclusion.java', 'LiveStageCleanup.java',
    'PlatformCapabilities.java', 'SecureWindowPolicy.java', 'ShellV2Result.java',
    'StylusInputPolicy.java', 'SyncScrollPolicy.java', 'PairSync.java', 'TouchScrollGesture.java', 'SplitEmphasis.java', 'SplitDrop.java',
    'DesktopSession.java', 'DesktopTaskbarRightClick.java', 'SpatialCanvasSession.java', 'SpatialDisplayPolicy.java', 'SpatialTilt.java', 'SliceGeometry.java', 'SliceSnap.java', 'TransferShelf.java',
    'StageLayout.java', 'StageCornerGesture.java', 'StagePresentation.java', 'StageMenuCustomization.java', 'StageSelection.java', 'WorkspaceModeSpec.java',
    'StageChromePolicy.java', 'StageSettingsSpec.java', 'WindowActionSpec.java', 'DividerActionSpec.java',
    'HyperRibbonSession.java', 'HyperQuickNavMath.java', 'ResizeVeilPolicy.java',
    'CardPlacement.java', 'ParallelSession.java', 'ParallelDividerPlan.java', 'OpenCanvasSession.java', 'OpenCanvasPair.java', 'OpenCanvasLayout.java', 'OpenCanvasPinchGesture.java', 'OpenCanvasPeekGesture.java',
    'OneStepLayout.java', 'OneStepVideo.java', 'OneStepReplacement.java', 'OneStepTrayState.java', 'OneStepSharePolicy.java', 'OneStepHeaderApps.java',
    'TransferPolicy.java', 'TransferDelivery.java', 'ContentGrabPolicy.java',
    'StageReenterPolicy.java', 'StageRefreshRatePolicy.java', 'SceneDiagnosticsQueue.java', 'PreviewCopy.java', 'ScreenOffPolicy.java', 'PlayerBrightness.java', 'StandaloneWatchPolicy.java',
    'RailLazyLoadPolicy.java', 'CardSession.java', 'PaneLayout.java', 'WindowLoadQueue.java',
    'ScreenOnPolicy.java', 'HomeLayout.java', 'RailRadialMenuLayout.java',
    'WindowCanvasPolicy.java', 'ImeCanvasCompat.java', 'TaskHandoff.java',
    'TaskTerminationPolicy.java', 'TaskRestore.java', 'EntryRoute.java', 'AdbEndpointIdentity.java',
    'AdbEndpointCatalog.java', 'AdbPrerequisites.java', 'RootActivationPolicy.java',
    'DockModel.java', 'MultitouchGesture.java', 'BridgeSource.java', 'ShizukuAccess.java',
    'InputFocusGate.java', 'MousePorts.java', 'LiveKeyCoordinator.java', 'LiveLaunchPolicy.java', 'AppLockPolicy.java',
    'CrossAppLaunchPolicy.java', 'ExternalTaskActivationPolicy.java', 'NotificationRoutes.java', 'AppCapabilitySignals.java', 'AppCapabilityProfiler.java',
    'ViewportPlanner.java', 'AppSearchIndex.java', 'AppPickerLayout.java', 'RotationHysteresisPolicy.java',
    'AppOrientationPolicy.java', 'LiveTouchQueue.java', 'LiveTouchTracker.java',
    'ActivityProbePolicy.java', 'PowerMonitorPolicy.java', 'StageReclaimPolicy.java',
    'QuickSettingsTilePolicy.java', 'WorkbenchUriPolicy.java', 'WorkbenchUriDispatch.java', 'DesktopGesture.java', 'DesktopGestureState.java', 'GestureEntry.java', 'CornerEntryPolicy.java', 'DesktopTouchPanel.java', 'DesktopTrayPolicy.java', 'LiveCanvasPolicy.java', 'LiveMirrorPolicy.java',
    'ExternalDisplayPolicy.java', 'ExternalOutput.java', 'TrackpadEngine.java', 'TrackpadPointer.java', 'TrackpadScroll.java', 'ExternalInputCodec.java',
}
for path in sorted(root.rglob('*.java')):
    rel = path.relative_to(root)
    sources[rel] = path.read_text()
    imports = re.findall(r'^import\s+([\w.]+);', sources[rel], re.MULTILINE)
    for dependency in imports:
        if dependency.startswith('rikka.shizuku.') and rel.parts[0] != 'activation':
            errors.append(f'{rel}: Shizuku SDK is only allowed in activation/')
        if rel.parts[0] == 'model':
            allowed = dependency.startswith(('java.', 'cn.paperfly.workbench.model.'))
        elif rel.parts[0] == 'data':
            allowed = dependency.startswith(('java.', 'org.json.', 'cn.paperfly.workbench.model.',
                                              'cn.paperfly.workbench.data.')) or dependency in android_storage
        elif path.name in pure_java:
            allowed = dependency.startswith(('java.', 'cn.paperfly.workbench.model.'))
        else:
            continue
        if not allowed:
            errors.append(f'{rel}: invalid layer dependency {dependency}')

for name in ['MainActivity.java', 'StageActivity.java']:
    text = (root / name).read_text()
    if re.search(r'\.(?:get|put)String\("components"', text):
        errors.append(f'{name}: legacy component storage bypasses WorkspaceRepository')

main_text = (root / 'MainActivity.java').read_text()
on_start = re.search(r'protected void onStart\(\)\{.*?\n    \}', main_text, re.DOTALL)
if on_start is not None and 'StageActivity.closeForLaunch()' in on_start.group(0):
    errors.append('MainActivity.java: onStart must not close a retained Stage session')
stage_text = (root / 'StageActivity.java').read_text()
if re.search(r'onTrimMemory\(int level\)\{[^}]*TRIM_MEMORY_BACKGROUND', stage_text):
    errors.append('StageActivity.java: ordinary background trim must not end the retained session')

manifest = (root.parents[3] / 'AndroidManifest.xml').read_text()
main_activity = re.search(r'<activity\s+android:name="\.MainActivity"(.*?)</activity>', manifest, re.DOTALL)
if main_activity is None or 'android.intent.category.LAUNCHER' not in main_activity.group(1):
    errors.append('AndroidManifest.xml: MainActivity must be the direct desktop entry')
if 'android:name=".LauncherActivity"' in manifest:
    errors.append('AndroidManifest.xml: remove the noHistory launcher trampoline')
stage_activity = re.search(r'<activity\s+android:name="\.StageActivity"[^>]*', manifest)
if stage_activity is None or 'android:launchMode="singleTask"' not in stage_activity.group(0) or 'android:taskAffinity=".stage"' not in stage_activity.group(0):
    errors.append('AndroidManifest.xml: StageActivity must stay in its own singleTask affinity for warm recovery')

from public_hygiene import check_repo as check_public_hygiene
errors.extend(check_public_hygiene(Path(__file__).resolve().parents[1]))

# Report generation must never change the result of the boundary checks.
try:
    from architecture_health import write_report
    report = write_report(Path(__file__).resolve().parents[1], sources, errors)
    print(f'架构健康图已刷新  {report}')
except Exception as exc:
    print(f'架构健康图未刷新，旧图可能已过期  {exc}', file=sys.stderr)

if errors:
    print('\n'.join(errors), file=sys.stderr)
    sys.exit(1)
print('Architecture boundaries passed: model, storage, layout and legacy persistence access.')
