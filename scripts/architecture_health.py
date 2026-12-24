"""Build an offline map from the same Java sources and findings as the boundary check."""
from collections import Counter
from datetime import datetime
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

from architecture_features import FEATURES

PACKAGE = 'app/src/main/java/cn/paperfly/workbench'
WINDOW = 100
MIN_SAMPLE = 20
LARGE = 1000
FREQUENT_PERCENT = 10

# Logical responsibilities, in reading order. New subpackage files inherit their group.
LABELS = {
    'activation': ('激活与连接', 'ActivationHost'),
    'home': ('首页与入口', 'MainActivity'),
    'update': ('软件更新', 'UpdateClient'),
    'ui': ('界面组件', 'StageDock'),
    'stage': ('工作台宿主', 'StageActivity'),
    'service': ('窗口服务', 'LiveWindowEngine'),
    'layout': ('会话与布局', 'CardSession'),
    'model': ('配置模型', 'WorkspaceLibrary'),
    'data': ('配置存储', 'WorkspacePersistence'),
    'other': ('待归类', ''),
}

# Most files share one package. Require explicit ownership instead of guessing by prefix.
ROOT_CLASSES = {
    'home': set('''
        AppCatalog AppLaunchEntries AppListOrder AppMetadataReader AppSearchIndex CloneApplications
        CloneUserPolicy DesktopGestureSettings EntryPresentation EntryRoute HomeAppAssets HomeLayout HomePresentation HomeScreen
        HomeWorkspacePreview MainActivity NotificationRoutes PackageEvents QuickSettingsTilePolicy RecentEntry
        UrlSchemePanel WorkbenchNotificationListener WorkbenchTileService WorkbenchUriActivity WorkbenchUriDispatch WorkbenchUriPolicy
        WorkspaceManager WorkspaceShortcuts
    '''.split()),
    'activation': set('''
        Activation ActivationHost BridgeAccess BridgeProvider BridgeSource BridgeState
        ShizukuWorkbenchService StandaloneServer StandaloneWatchPolicy WorkbenchController
    '''.split()),
    'update': {'SoftwareUpdateActivity'},
    'stage': set('''
        EdgeBackGesture GestureEntry GestureWindowCallback HostTouchLayer InputFocusGate LiveDisplayMirror LiveMirrorPolicy MultitouchGesture
        OpenCanvasModeController PlayerBrightness PowerOverlayView RailActivityPolicy RailLazyLoadPolicy SceneDiagnosticsQueue ScreenOffPolicy ScreenOnPolicy StageActivity
        StageBackGesture StageKeyboard StageReclaimPolicy StageReenterPolicy StageRefreshRatePolicy
        StageRotationController StageTouchGestures WindowLoadQueue
    '''.split()),
    'service': set('''
        ActivityProbePolicy AppCapabilityProfiler AppCapabilitySignals AppLockPolicy CloneDirectLaunch CornerEntryPolicy CornerWindowGuard
        CrossAppLaunchPolicy DesktopGesture DesktopGestureMonitor DesktopTouchPanel EmptyDisplayRecovery InputPolicy LiveActivityLayout LiveBrightness LiveCanvasArea
        LiveCanvasPolicy LiveCanvasSync LiveDisplay LiveFocusPolicy LiveInputCompatibility
        LiveInputSync LiveKeyCoordinator LiveLaunchPolicy LivePower LiveSecureWindowWatcher
        LiveStageCleanup LiveTaskCompat LiveTaskHandoff LiveTaskOrientationWatcher
        LiveTaskTermination LiveTaskTransaction LiveTaskVisibility LiveTouchQueue LiveTouchTracker
        LiveWindowActivity LiveWindowEngine MemorySampler PlatformCapabilities PowerMonitorPolicy
        PowerSampler PrivilegedServiceContext PssParser RecentTaskAccess SecureWindowPolicy
        StageEngine StylusInputPolicy TaskHandoff TaskRestore TaskTerminationPolicy
        TaskTransactionBridge WindowCompat WorkbenchService
    '''.split()),
    'layout': set('''
        AppOrientationPolicy AppPanelGeometry AppPickerLayout CanvasBudget CanvasCommitQueue CanvasMotionMapper
        CanvasSize CardSession DesktopSession DividerActionSpec WorkspaceModeSpec DockModel FreeformGestureExclusion ImeCanvasCompat InstancePolicy
        LayoutEngine OpenCanvasLayout OpenCanvasPair OpenCanvasPeekGesture OpenCanvasPinchGesture OpenCanvasSession PaneLayout ParallelLayout ParallelDividerPlan ParallelSession
        PortraitCompatibility RailLayout RailRadialMenuLayout RotationHysteresisPolicy StageCardPose StageChromePolicy
        StageFullscreenMotion StageGeometry StageLayout StageMotion StagePresentation StageSettingsSpec StageSlots
        ViewportPlanner WindowActionSpec WindowCanvasPolicy
    '''.split()),
    'ui': set('''
        AppPanel ApplicationSetEditor DesktopModeController DesktopTaskbar DividerActionMenu DockAutoHide DockCatalog DockDragOverlay DockFolderEditor
        DockMenuPresentation DockPopover DockPreferencesPanel FloatingHubEditor HostImeLayer HostModalSurface
        ImeCompatBanner InsetBackdropHost MemorySamplingPolicy NotificationSettingsPanel ParallelControlsPresentation
        OpenCanvasLayoutPicker OpenCanvasOverlay OpenCanvasResizePreview
        ParallelDividerMenu ParallelDividers ParallelDockGesture ParallelDockHandle TiledDockHandle ParallelDropFeedback HyperQuickNavOverlay
        ParallelEdgeDrop ParallelEdgeGesture ParallelLayoutPicker ParallelSlotPicker ParallelWindowControls
        PickerBackdrop PortraitLayoutHint PreviewCopy RailAppBadge RailFramePreview RailGesture RailRadialMenu
        SecureWindowBanner ShortcutsPanel SplitCardPanel SplitDivider SplitWindowMenu StageControls
        StageDock StageLoadingView StageMenu StageMenuCustomization StageMenuCustomizerPanel StageMenuPresentation StageMorePanel StageScene
        TopRailHandle TransitionScale WallpaperBackdrop WindowActionMenu WindowArrangementPanel WindowArrangementPreview WindowChrome WindowHandleRenderer
        WorkbenchDialog WorkbenchFloatingHub WorkbenchIcon WorkbenchUi WorkspaceBackground WorkspaceLabels
        WorkspaceStylePanel
    '''.split()),
}


def owner(path):
    if len(path.parts) > 1:
        package = path.parts[0]
        return package if package in ('activation', 'model', 'data', 'update') else 'other'
    return next((key for key, names in ROOT_CLASSES.items() if path.stem in names), 'other')


def history(project):
    """Each commit contributes at most once per path. Exclude merges and test-only changes."""
    try:
        log = subprocess.run(
            ['git', 'log', '--no-merges', f'-{WINDOW}', '--format=%x00%H', '--name-only', '-z',
             '--no-renames', f'--relative={PACKAGE}', '--', f':(glob){PACKAGE}/**/*.java'],
            cwd=project, capture_output=True, text=True, encoding='utf-8', timeout=5, check=True)
    except (OSError, subprocess.SubprocessError, UnicodeError):
        return []
    # Git separates commits with two NULs, and paths with one. Preserve non-ASCII names.
    commits = []
    for chunk in log.stdout.strip('\0').split('\0\0'):
        _, _, paths = chunk.partition('\0\n')
        if paths:
            commits.append(set(paths.split('\0')))
    return commits


def feature_index(sources):
    """Keep stale links visible when a class is renamed or removed."""
    result = []
    for group, entries in FEATURES.items():
        for label, detail, stems in entries:
            paths = [stem + '.java' for stem in stems.split()]
            missing = [name for name in paths if Path(name) not in sources]
            result.append(dict(group=group, label=label, detail=detail, paths=paths, missing=missing))
    return result


def analyse(sources, commits, errors):
    counts = Counter(name for commit in commits for name in commit)
    sample = len(commits)
    files = []
    for path, source in sources.items():
        name = path.as_posix()
        hits = counts[name]
        lines = len(source.splitlines())
        large = lines >= LARGE
        frequent = sample >= MIN_SAMPLE and hits * 100 >= sample * FREQUENT_PERCENT
        files.append(dict(path=name, group=owner(path), lines=lines,
                          hits=hits, large=large, frequent=frequent))
    files.sort(key=lambda f: (not (f['large'] and f['frequent']), -f['hits'], -f['lines'], f['path']))
    top = set([f['path'] for f in files if f['large'] and f['frequent']][:2])
    together = sum(top <= commit for commit in commits) if len(top) == 2 else None
    return dict(files=files, together=together, labels=LABELS, features=feature_index(sources),
                errors=errors, sample=sample, minimum=MIN_SAMPLE,
                large=LARGE, percent=FREQUENT_PERCENT)


def write_report(project, sources, errors):
    report = analyse(sources, history(project), errors)
    report['generated'] = datetime.now().astimezone().strftime('%Y-%m-%d %H:%M %z')
    template = Path(__file__).with_name('architecture_health.html.in').read_text(encoding='utf-8')
    # No source text, Git messages or absolute machine paths in the embedded dataset.
    payload = json.dumps(report, ensure_ascii=False).replace('<', r'\u003c')
    html = template.replace('/*REPORT*/', payload)
    target = project / '.runtime/architecture-health.html'
    target.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=target.parent) as tmp:
        pending = Path(tmp) / target.name
        pending.write_text(html, encoding='utf-8')
        pending.replace(target)
    return target
