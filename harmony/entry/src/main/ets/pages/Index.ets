import { LengthMetrics } from '@kit.ArkUI';

import { common } from '@kit.AbilityKit';
import { WorkspaceStore } from '../data/WorkspaceStore';
import {
  activateCombination, AppTarget, BACKGROUNDS, CardMode, copyWorkspace, createWorkspace, emptyLibrary,
  promoteCard, removeCombination, replaceCombination, saveCombination, targetKey, withRemovedCard, withTarget,
  Workspace, WorkspaceCard, WorkspaceLibrary
} from '../model/Workspace';
import { AppCatalog } from '../platform/AppCatalog';
import { WorkbenchPlatform } from '../platform/WorkbenchPlatform';
import { AppPicker } from '../ui/AppPicker';
import { WorkspaceEditor } from '../ui/WorkspaceEditor';
import { ACCENT, ACCENT_INK, BACKDROP, BORDER, ERROR, MUTED, PANEL, SURFACE, TEXT } from '../ui/WorkbenchTheme';

interface ModeOption {
  title: string;
  value: CardMode;
}

const MODES: ModeOption[] = [
  { title: '默认', value: 'default' },
  { title: '紧凑', value: 'compact' },
  { title: '仅图标', value: 'icons' }
];
const BACKGROUND_NAMES: string[] = ['深蓝', '墨绿', '深紫', '暖棕'];

@Entry
@Component
struct Index {
  @State private library: WorkspaceLibrary = emptyLibrary();
  @State private route: string = 'loading';
  @State private editorDraft: Workspace = createWorkspace('');
  @State private editorId: string = '';
  @State private editorFromStage: boolean = false;
  @State private pickerVisible: boolean = false;
  @State private catalogApps: AppTarget[] = [];
  @State private catalogLoading: boolean = false;
  @State private catalogFailed: boolean = false;
  @State private busy: boolean = false;
  @State private opening: boolean = false;
  @State private menu: boolean = false;
  @State private fullscreen: boolean = false;
  @State private notice: string = '';
  @State private viewportWidth: number = 390;
  private alive: boolean = false;
  private store?: WorkspaceStore;
  private context?: common.UIAbilityContext;

  aboutToAppear(): void {
    this.alive = true;
    this.context = this.getUIContext().getHostContext() as common.UIAbilityContext;
    this.store = new WorkspaceStore(this.context);
    this.load();
  }

  aboutToDisappear(): void {
    this.alive = false;
  }

  onBackPress(): boolean {
    if (this.busy) {
      return true;
    }
    if (this.pickerVisible) {
      this.closePicker();
      return true;
    }
    if (this.menu) {
      this.menu = false;
      return true;
    }
    if (this.route === 'editor') {
      this.closeEditor();
      return true;
    }
    if (this.fullscreen) {
      this.changeFullscreen(false);
      return true;
    }
    return false;
  }

  private async load(): Promise<void> {
    if (!this.store || this.busy) {
      return;
    }
    this.busy = true;
    this.route = 'loading';
    this.notice = '';
    try {
      const saved = await this.store.load();
      if (this.alive) {
        this.library = saved;
        this.route = saved.current.cards.length ? 'stage' : 'home';
      }
    } catch (error) {
      if (this.alive) {
        this.notice = (error as Error).message || '工作台配置无法读取';
        this.route = 'error';
      }
    } finally {
      this.busy = false;
    }
  }

  private async commit(next: WorkspaceLibrary): Promise<boolean> {
    if (!this.store || this.busy) {
      return false;
    }
    this.busy = true;
    this.notice = '';
    try {
      await this.store.save(next);
      if (this.alive) {
        this.library = next;
      }
      return this.alive;
    } catch (error) {
      if (this.alive) {
        this.notice = (error as Error).message || '保存失败，请重试';
      }
      return false;
    } finally {
      this.busy = false;
    }
  }

  private async launch(target: AppTarget): Promise<void> {
    if (!this.context || !this.alive || this.opening) {
      return;
    }
    this.opening = true;
    this.notice = '';
    try {
      await WorkbenchPlatform.openTarget(this.context, target);
    } catch (error) {
      if (this.alive) {
        this.notice = target.label + ' · ' + (error as Error).message;
      }
    } finally {
      this.opening = false;
    }
  }

  private async changeFullscreen(fullscreen: boolean): Promise<boolean> {
    if (this.fullscreen === fullscreen) {
      return true;
    }
    if (this.busy) {
      return false;
    }
    this.busy = true;
    this.notice = '';
    try {
      await WorkbenchPlatform.setFullscreen(fullscreen);
      if (this.alive) {
        this.fullscreen = fullscreen;
      }
      return this.alive;
    } catch (error) {
      this.notice = '系统未能切换工作台全屏，请重试';
      return false;
    } finally {
      this.busy = false;
    }
  }

  private async showHome(): Promise<void> {
    if (await this.changeFullscreen(false)) {
      this.menu = false;
      this.notice = '';
      this.route = 'home';
    }
  }

  private showAdd(): void {
    if (this.busy || this.opening) {
      return;
    }
    this.notice = '';
    this.pickerVisible = true;
    this.refreshCatalog();
  }

  private closePicker(): void {
    if (!this.busy) {
      this.pickerVisible = false;
      this.notice = '';
    }
  }

  private async refreshCatalog(): Promise<void> {
    if (this.catalogLoading) {
      return;
    }
    this.catalogLoading = true;
    this.catalogFailed = false;
    try {
      this.catalogApps = await AppCatalog.load();
    } catch (_) {
      this.catalogApps = [];
      this.catalogFailed = true;
    } finally {
      this.catalogLoading = false;
    }
  }

  private showCombination(workspace?: Workspace, fromStage: boolean = false): void {
    if (this.busy) {
      return;
    }
    this.editorDraft = workspace ? copyWorkspace(workspace) : createWorkspace('');
    this.editorId = fromStage ? '' : workspace?.id ?? '';
    this.editorFromStage = fromStage;
    this.menu = false;
    this.notice = '';
    this.route = 'editor';
    this.refreshCatalog();
  }

  private closeEditor(): void {
    if (!this.busy) {
      this.notice = '';
      this.route = this.editorFromStage ? 'stage' : 'home';
    }
  }

  private async addTarget(target: AppTarget): Promise<void> {
    const next = withTarget(this.library.current, target);
    if (await this.commit({ current: next, saved: this.library.saved })) {
      this.closePicker();
      await this.launch(target);
    }
  }

  private async storeCombination(workspace: Workspace): Promise<void> {
    try {
      const next = this.editorId
        ? replaceCombination(this.library, this.editorId, workspace)
        : saveCombination(this.library, workspace);
      if (await this.commit(next)) {
        this.closeEditor();
      }
    } catch (error) {
      this.notice = (error as Error).message;
    }
  }

  private async openCombination(workspace: Workspace): Promise<void> {
    try {
      if (await this.commit(activateCombination(this.library, workspace.id))) {
        this.route = 'stage';
      }
    } catch (error) {
      this.notice = (error as Error).message;
    }
  }

  private async confirmDelete(workspaceId: string): Promise<void> {
    try {
      await this.commit(removeCombination(this.library, workspaceId));
    } catch (error) {
      this.notice = (error as Error).message;
    }
  }

  private deleteCombination(workspace: Workspace): void {
    this.getUIContext().showAlertDialog({
      title: '删除应用组合',
      message: '删除「' + workspace.name + '」？',
      primaryButton: { value: '取消', action: () => {} },
      secondaryButton: {
        value: '删除',
        fontColor: '#B53F31',
        action: () => { this.confirmDelete(workspace.id); }
      }
    });
  }

  private chooseCard(id: string): void {
    const next = promoteCard(this.library.current, id);
    this.commit({ current: next, saved: this.library.saved });
  }

  private async removePrimary(): Promise<void> {
    const primary = this.library.current.cards[0];
    if (!primary) {
      return;
    }
    if (await this.commit({
      current: withRemovedCard(this.library.current, primary.id), saved: this.library.saved
    })) {
      this.menu = false;
    }
  }

  private updateStyle(mode: CardMode, background: string): void {
    const current = copyWorkspace(this.library.current);
    current.style = { cardMode: mode, background: background };
    this.commit({ current: current, saved: this.library.saved });
  }

  private catalog(): AppTarget[] {
    const targets = new Map<string, AppTarget>();
    const workspaces = [this.library.current].concat(this.library.saved);
    for (const workspace of workspaces) {
      for (const card of workspace.cards) {
        for (const target of card.targets) {
          if (!targets.has(targetKey(target))) {
            targets.set(targetKey(target), target);
          }
        }
      }
    }
    for (const app of this.catalogApps) {
      if (!targets.has(targetKey(app))) {
        targets.set(targetKey(app), app);
      }
    }
    return Array.from(targets.values());
  }

  private currentKeys(): string[] {
    const keys: string[] = [];
    for (const card of this.library.current.cards) {
      for (const target of card.targets) {
        keys.push(targetKey(target));
      }
    }
    return keys;
  }

  private workspaceSummary(workspace: Workspace): string {
    const names = workspace.cards.map((card: WorkspaceCard) =>
      card.targets.map((app: AppTarget) => app.label).join(' + '));
    return names.length ? names.join(' · ') : '尚未添加应用';
  }

  private initials(label: string): string {
    return Array.from(label).slice(0, 1).join('').toUpperCase();
  }

  private linkHost(url: string): string {
    return url.split(/[?#]/)[0].split('://').slice(1).join('://').split('/')[0] || url.split(':')[0];
  }

  private railWidth(): number {
    const base = this.viewportWidth >= 680 ? Math.min(156, this.viewportWidth * 0.19) : Math.min(102, this.viewportWidth * 0.26);
    const mode = this.library.current.style.cardMode;
    if (mode === 'icons') {
      return Math.min(base, this.viewportWidth >= 680 ? 68 : 64);
    }
    return mode === 'compact' ? base * 0.82 : base;
  }

  @Builder
  private action(label: string, run: () => void, prominent: boolean = false) {
    Button(label, { type: ButtonType.Normal })
      .height(44)
      .padding({ left: 16, right: 16 })
      .borderRadius(12)
      .backgroundColor(prominent ? ACCENT : SURFACE)
      .fontColor(prominent ? ACCENT_INK : TEXT)
      .fontSize(14)
      .fontWeight(FontWeight.Medium)
      .enabled(!this.busy && !this.opening)
      .onClick(run)
  }

  @Builder
  private appMark(label: string, size: number) {
    Text(this.initials(label))
      .fontSize(Math.round(size * 0.38))
      .fontWeight(FontWeight.Bold)
      .fontColor(ACCENT)
      .width(size)
      .height(size)
      .textAlign(TextAlign.Center)
      .backgroundColor('#203C4B')
      .border({ width: 1, color: '#355466', radius: Math.round(size * 0.24) })
  }

  @Builder
  private status() {
    if (this.notice.length > 0) {
      Text(this.notice)
        .fontSize(13)
        .fontColor(ERROR)
        .padding({ left: 14, right: 14, top: 9, bottom: 9 })
        .width('100%')
        .borderRadius(10)
        .backgroundColor('#37242A')
        .accessibilityGroup(true)
    }
  }

  @Builder
  private home() {
    Scroll() {
      Column({ space: 26 }) {
        Row({ space: 12 }) {
          Image($r('app.media.workbench_icon'))
            .width(42).height(42).borderRadius(10)
          Text('开放工作台').fontSize(24).fontWeight(FontWeight.Bold).fontColor(TEXT)
        }
        .width('100%')
        Column({ space: 18 }) {
          Column({ space: 7 }) {
            Text('当前工作台').fontSize(25).fontWeight(FontWeight.Bold).fontColor(TEXT)
            Text(this.workspaceSummary(this.library.current))
              .fontSize(14).fontColor(MUTED).maxLines(2).textOverflow({ overflow: TextOverflow.Ellipsis })
          }
          .width('100%').alignItems(HorizontalAlign.Start)
          if (this.library.current.cards.length) {
            Row({ space: 8 }) {
              ForEach(this.library.current.cards.slice(0, 5), (card: WorkspaceCard) => {
                this.appMark(card.targets[0].label, 40)
              }, (card: WorkspaceCard) => card.id)
            }
          }
          this.action(this.library.current.cards.length ? '继续工作台' : '进入工作台', () => {
            this.notice = '';
            this.route = 'stage';
          }, true)
        }
        .width('100%').padding(this.viewportWidth >= 680 ? 30 : 22)
        .alignItems(HorizontalAlign.Start)
        .border({ width: 1, color: BORDER, radius: 24 })
        .linearGradient({ angle: 130, colors: [['#1A3544', 0], [PANEL, 0.95]] })
        Column({ space: 12 }) {
          Row() {
            Text('应用组合').fontSize(20).fontColor(TEXT).fontWeight(FontWeight.Bold).layoutWeight(1)
            this.action('新建组合', () => { this.showCombination(); })
          }
          .width('100%')
          if (!this.library.saved.length) {
            Text('把常用应用存为组合，下次一起载入工作台。')
              .fontSize(14).fontColor(MUTED).padding({ top: 8, bottom: 8 })
          }
          ForEach(this.library.saved, (workspace: Workspace) => {
            Column({ space: 10 }) {
              Column({ space: 5 }) {
                Text(workspace.name).fontSize(17).fontWeight(FontWeight.Medium).fontColor(TEXT)
                Text(this.workspaceSummary(workspace))
                  .fontSize(13).fontColor(MUTED).maxLines(2).textOverflow({ overflow: TextOverflow.Ellipsis })
              }
              .width('100%').alignItems(HorizontalAlign.Start)
              Flex({ wrap: FlexWrap.Wrap, space: { main: LengthMetrics.vp(8), cross: LengthMetrics.vp(8) } }) {
                this.action('进入组合', () => { this.openCombination(workspace); }, true)
                this.action('编辑', () => { this.showCombination(workspace); })
                this.action('删除', () => { this.deleteCombination(workspace); })
              }
            }
            .width('100%').padding(15)
            .border({ width: 1, color: BORDER, radius: 16 })
            .backgroundColor(PANEL)
          }, (workspace: Workspace) => workspace.id + workspace.name + this.workspaceSummary(workspace))
        }
        .width('100%').alignItems(HorizontalAlign.Start)
        this.status()
      }
      .constraintSize({ maxWidth: 880 })
      .width('100%').padding({ top: 26, left: 24, right: 24, bottom: 32 })
      .alignItems(HorizontalAlign.Start)
    }
    .width('100%').height('100%').align(Alignment.Top)
    .scrollBar(BarState.Auto)
  }

  @Builder
  private railCard(card: WorkspaceCard) {
    Button({ type: ButtonType.Normal }) {
      Column({ space: 6 }) {
        this.appMark(card.targets[0].label, this.library.current.style.cardMode === 'icons' ? 42 : 34)
        if (this.library.current.style.cardMode !== 'icons') {
          Text(card.targets[0].label).fontColor(TEXT).fontSize(11)
            .textOverflow({ overflow: TextOverflow.Ellipsis }).maxLines(1)
        }
      }
      .width('100%').padding({ left: 3, right: 3 })
    }
    .padding(0)
    .width('100%')
    .height(this.library.current.style.cardMode === 'default' ? 76 : 56)
    .border({ width: 1, color: BORDER, radius: 13 })
    .backgroundColor(PANEL)
    .accessibilityText('切换至 ' + card.targets[0].label)
    .enabled(!this.busy && !this.opening)
    .onClick(() => { this.chooseCard(card.id); })
  }

  @Builder
  private rail() {
    Column({ space: 12 }) {
      Scroll() {
        Column({ space: 12 }) {
          ForEach(this.library.current.cards.slice(1), (card: WorkspaceCard) => {
            this.railCard(card)
          }, (card: WorkspaceCard) => card.id + this.library.current.style.cardMode)
          Button('+', { type: ButtonType.Normal })
            .height(48).width('100%').fontSize(25).fontColor(ACCENT)
            .backgroundColor(PANEL)
            .border({ width: 1, color: BORDER, radius: 12 })
            .accessibilityText('添加应用')
            .enabled(!this.busy && !this.opening)
            .onClick(() => { this.showAdd(); })
        }
        .width('100%')
      }
      .layoutWeight(1).width('100%').align(Alignment.Top).scrollBar(BarState.Off)
      Button(this.railWidth() >= 96 ? '工作台' : '☰', { type: ButtonType.Normal })
        .width('100%').height(44).padding(0).fontSize(this.railWidth() >= 96 ? 13 : 20)
        .fontColor(TEXT).backgroundColor(SURFACE).borderRadius(12)
        .accessibilityText('工作台菜单')
        .enabled(!this.busy && !this.opening)
        .onClick(() => { this.menu = true; })
    }
    .width(this.railWidth())
    .height('100%')
  }

  @Builder
  private primaryContent() {
    Scroll() {
      Column({ space: 18 }) {
        if (this.library.current.cards.length > 0) {
          ForEach(this.library.current.cards[0].targets, (target: AppTarget) => {
            Column({ space: 12 }) {
              this.appMark(target.label, this.viewportWidth >= 680 ? 84 : 62)
              Text(target.label).fontSize(this.viewportWidth >= 680 ? 33 : 25).fontColor(TEXT)
                .textAlign(TextAlign.Center).fontWeight(FontWeight.Bold)
                .maxLines(2).textOverflow({ overflow: TextOverflow.Ellipsis })
              if (target.kind === 'link') {
                Text(this.linkHost(target.url)).fontSize(13).fontColor(MUTED)
                  .textAlign(TextAlign.Center).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
              }
              this.action('打开 ↗', () => { this.launch(target); }, true)
            }
            .width('100%').padding(10)
          }, (target: AppTarget) => target.id)
        } else {
          this.action('添加应用', () => { this.showAdd(); }, true)
        }
        this.status()
      }
      .width('100%').constraintSize({ maxWidth: 550 }).padding(16)
    }
    .width('100%').height('100%').align(Alignment.Center)
    .scrollBar(BarState.Auto).borderRadius(this.fullscreen ? 0 : 20)
    .border({ width: this.fullscreen ? 0 : 1, color: BORDER })
    .linearGradient({ angle: 155, colors: [['#192F3E', 0], [PANEL, 0.85]] })
  }

  @Builder
  private stage() {
    Column({ space: this.fullscreen ? 0 : 10 }) {
      if (!this.fullscreen) {
        Row({ space: 12 }) {
          this.action('‹ 首页', () => { this.showHome(); })
          Text(this.library.current.name).fontSize(20).fontWeight(FontWeight.Bold).fontColor(TEXT)
            .layoutWeight(1).maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
        }
        .width('100%').height(48)
      }
      Row({ space: 8 }) {
        this.rail()
        Column() {
          this.primaryContent()
        }
        .layoutWeight(1).height('100%')
      }
      .width('100%').layoutWeight(1)
    }
    .width('100%').height('100%')
    .padding({ left: 8, right: this.fullscreen ? 0 : 8, top: this.fullscreen ? 0 : 8, bottom: this.fullscreen ? 0 : 8 })
    .backgroundColor(this.library.current.style.background)
  }

  @Builder
  private stageMenu() {
    Stack({ alignContent: Alignment.BottomStart }) {
      Column()
        .width('100%').height('100%').backgroundColor('#99070C13')
        .onClick(() => { if (!this.busy) { this.menu = false; } })
      Scroll() {
        Column({ space: 15 }) {
          Row() {
            Text('工作台').fontSize(20).fontWeight(FontWeight.Bold).fontColor(TEXT).layoutWeight(1)
            this.action('完成', () => { this.menu = false; })
          }
          .width('100%')
          this.action(this.fullscreen ? '退出工作台全屏' : '整个工作台全屏', () => {
            this.changeFullscreen(!this.fullscreen).then((changed: boolean) => {
              if (changed) {
                this.menu = false;
              }
            });
          })
          Text('侧栏外观').fontSize(14).fontColor(MUTED)
          Flex({ wrap: FlexWrap.Wrap, space: { main: LengthMetrics.vp(6), cross: LengthMetrics.vp(6) } }) {
            ForEach(MODES, (mode: ModeOption) => {
              this.action(mode.title, () => {
                this.updateStyle(mode.value, this.library.current.style.background);
              }, this.library.current.style.cardMode === mode.value)
            }, (mode: ModeOption) => mode.value + this.library.current.style.cardMode)
          }
          Text('背景').fontSize(14).fontColor(MUTED)
          Row({ space: 8 }) {
            ForEach(BACKGROUNDS, (color: string, index: number) => {
              Button(this.library.current.style.background === color ? '✓' : '', { type: ButtonType.Normal })
                .width(44).height(44).padding(0).borderRadius(12)
                .fontColor(ACCENT).backgroundColor(color)
                .border({ width: this.library.current.style.background === color ? 2 : 1, color: ACCENT })
                .accessibilityText(BACKGROUND_NAMES[index] +
                  (this.library.current.style.background === color ? '，已选择' : ''))
                .enabled(!this.busy)
                .onClick(() => { this.updateStyle(this.library.current.style.cardMode, color); })
            }, (color: string) => color + this.library.current.style.background)
          }
          Flex({ wrap: FlexWrap.Wrap, space: { main: LengthMetrics.vp(8), cross: LengthMetrics.vp(8) } }) {
            if (this.library.current.cards.length) {
              this.action('另存为组合', () => { this.showCombination(this.library.current, true); })
              this.action('移出主卡片', () => { this.removePrimary(); })
            }
            this.action('返回首页', () => { this.showHome(); })
          }
          this.status()
        }
        .width('100%').padding(16).alignItems(HorizontalAlign.Start)
      }
      .width('100%').constraintSize({ maxWidth: 360, maxHeight: '94%' })
      .backgroundColor(PANEL).border({ width: 1, color: BORDER, radius: 20 })
      .align(Alignment.Top).scrollBar(BarState.Auto)
      .margin(8)
    }
    .width('100%').height('100%')
  }

  @Builder
  private appPicker() {
    Stack() {
      Column()
        .width('100%').height('100%').backgroundColor('#96070C13')
        .onClick(() => { this.closePicker(); })
      Column() {
        this.status()
        Column() {
          AppPicker({
            entries: this.catalog(), selectedKeys: this.currentKeys(), multiple: false,
            loading: this.catalogLoading, failed: this.catalogFailed,
            onPick: (target: AppTarget) => { this.addTarget(target); },
            onClose: () => { this.closePicker(); },
            onRetry: () => { this.refreshCatalog(); }
          })
        }
        .layoutWeight(1).width('100%')
        .enabled(!this.busy)
      }
      .width('92%').height('80%')
      .constraintSize({ maxWidth: 580, maxHeight: 530 })
      .backgroundColor(PANEL).border({ width: 1, color: BORDER, radius: 22 }).clip(true)
    }
    .width('100%').height('100%')
  }

  build() {
    Stack() {
      if (this.route === 'home') {
        this.home()
      } else if (this.route === 'stage') {
        Column() {
          this.stage()
        }
        .width('100%').height('100%')
        .enabled(!this.menu && !this.pickerVisible)
      } else if (this.route === 'editor') {
        Column() {
          if (this.notice) {
            this.status()
          }
          Column() {
            WorkspaceEditor({
              draft: this.editorDraft, catalog: this.catalog(), loading: this.catalogLoading, failed: this.catalogFailed,
              onRetry: () => { this.refreshCatalog(); },
              onCancel: () => { this.closeEditor(); },
              onSave: (workspace: Workspace) => { this.storeCombination(workspace); }
            })
          }
          .width('100%').layoutWeight(1)
          .enabled(!this.busy)
        }
        .width('100%').height('100%')
      } else {
        Column({ space: 14 }) {
          if (this.route === 'loading') {
            LoadingProgress().width(34).height(34).color(ACCENT)
            Text('正在读取工作台').fontSize(15).fontColor(MUTED)
          } else {
            this.status()
            this.action('重新读取', () => { this.load(); }, true)
          }
        }
        .width('100%').constraintSize({ maxWidth: 450 }).padding(24)
      }
      if (this.menu && this.route === 'stage') {
        this.stageMenu()
      }
      if (this.pickerVisible && this.route === 'stage') {
        this.appPicker()
      }
    }
    .width('100%').height('100%').backgroundColor(BACKDROP)
    .onAreaChange((_old: Area, area: Area) => {
      const width = Number(area.width);
      if (width > 0 && width !== this.viewportWidth) {
        this.viewportWidth = width;
      }
    })
  }
}
