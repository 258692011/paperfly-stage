import {
  AppTarget, Workspace, WorkspaceCard, copyWorkspace, createCard, createWorkspace, isWorkspaceName,
  promoteCard, targetKey, withRemovedCard
} from '../model/Workspace';
import { ACCENT, ACCENT_INK, BACKDROP, ERROR, MUTED, PANEL, SURFACE, TEXT } from './WorkbenchTheme';

@Component
export struct WorkspaceEditor {
  @Prop draft: Workspace = createWorkspace('新建组合');
  @Prop catalog: AppTarget[] = [];
  @Prop loading: boolean = false;
  @Prop failed: boolean = false;
  onRetry: () => void = () => {};
  onCancel: () => void = () => {};
  onSave: (workspace: Workspace) => void = () => {};

  @State private workspace: Workspace = createWorkspace('新建组合');
  @State private name: string = '';
  @State private query: string = '';

  aboutToAppear(): void {
    this.workspace = copyWorkspace(this.draft);
    this.name = this.draft.name;
  }

  private selectedCard(key: string): WorkspaceCard | undefined {
    return this.workspace.cards.find((card: WorkspaceCard) =>
      card.targets.some((target: AppTarget) => targetKey(target) === key));
  }

  private matchingApps(): AppTarget[] {
    const search = this.query.trim().toLowerCase();
    return search.length === 0 ? this.catalog : this.catalog.filter((target: AppTarget) =>
      target.label.toLowerCase().includes(search));
  }

  private chooseTarget(target: AppTarget): void {
    const selected = this.selectedCard(targetKey(target));
    if (selected === undefined) {
      const workspace = copyWorkspace(this.workspace);
      workspace.cards.push(createCard(target));
      this.workspace = workspace;
    } else if (selected.targets.length === 1) {
      this.workspace = withRemovedCard(this.workspace, selected.id);
    }
  }

  private moveCard(index: number, offset: number): void {
    const destination = index + offset;
    if (index < 1 || destination < 1 || destination >= this.workspace.cards.length) {
      return;
    }
    const workspace = copyWorkspace(this.workspace);
    const card = workspace.cards[index];
    workspace.cards[index] = workspace.cards[destination];
    workspace.cards[destination] = card;
    this.workspace = workspace;
  }

  private save(): void {
    if (!isWorkspaceName(this.name) || this.workspace.cards.length === 0) {
      return;
    }
    const workspace = copyWorkspace(this.workspace);
    workspace.name = this.name.trim();
    this.onSave(workspace);
  }

  @Builder
  private heading() {
    Row({ space: 12 }) {
      Text('应用组合')
        .fontSize(28)
        .fontWeight(FontWeight.Bold)
        .fontColor(TEXT)
        .layoutWeight(1)
      Button('取消', { type: ButtonType.Normal })
        .fontColor(TEXT)
        .fontSize(14)
        .padding({ left: 16, right: 16 })
        .height(42)
        .backgroundColor(SURFACE)
        .borderRadius(12)
        .onClick(this.onCancel)
    }
    .width('100%')
    .padding({ left: 20, right: 20, top: 16, bottom: 16 })
  }

  @Builder
  private sectionTitle(label: string) {
    Text(label)
      .fontSize(17)
      .fontWeight(FontWeight.Medium)
      .fontColor(TEXT)
      .width('100%')
  }

  @Builder
  private appRow(target: AppTarget) {
    Button({ type: ButtonType.Normal }) {
      Row({ space: 12 }) {
        Text(target.label)
          .fontColor(TEXT)
          .fontSize(15)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .layoutWeight(1)
        Text(this.selectedCard(targetKey(target)) ? '已选' : '选择')
          .fontColor(this.selectedCard(targetKey(target)) ? ACCENT_INK : ACCENT)
          .fontSize(12)
          .fontWeight(FontWeight.Medium)
          .padding({ left: 8, right: 8, top: 4, bottom: 4 })
          .backgroundColor(this.selectedCard(targetKey(target)) ? ACCENT : Color.Transparent)
          .borderRadius(6)
      }
      .width('100%')
    }
    .width('100%')
    .height(48)
    .padding({ left: 12, right: 12 })
    .backgroundColor(SURFACE)
    .borderRadius(10)
    .accessibilityDescription(this.selectedCard(targetKey(target)) ? '已选' : '选择')
    .enabled((this.selectedCard(targetKey(target))?.targets.length ?? 0) < 2)
    .onClick(() => this.chooseTarget(target))
  }

  @Builder
  private appSelection() {
    Column({ space: 8 }) {
      this.sectionTitle('选择应用')
      if (this.catalog.length > 0) {
        TextInput({ placeholder: '搜索应用名称', text: this.query })
          .height(44)
          .width('100%')
          .fontSize(14)
          .fontColor(TEXT)
          .placeholderColor(MUTED)
          .backgroundColor(SURFACE)
          .borderRadius(10)
          .maxLength(80)
          .accessibilityText('按名称搜索应用')
          .onChange((value: string) => this.query = value)
        if (this.matchingApps().length === 0) {
          Text('未找到匹配的应用').fontColor(MUTED).fontSize(14).width('100%')
        }
        ForEach(this.matchingApps(), (target: AppTarget) => {
          this.appRow(target)
        }, (target: AppTarget) => targetKey(target))
      } else if (!this.loading && !this.failed) {
        Text('暂无可选应用').fontColor(MUTED).fontSize(14).width('100%')
      }
      if (this.loading) {
        Row({ space: 8 }) {
          LoadingProgress().width(18).height(18).color(ACCENT)
          Text('正在加载可选应用').fontColor(MUTED).fontSize(13)
        }
        .width('100%')
        .padding({ top: 12, bottom: 12 })
        .justifyContent(FlexAlign.Center)
      } else if (this.failed) {
        Row({ space: 8 }) {
          Text('应用列表暂时无法读取').fontColor(ERROR).fontSize(13).layoutWeight(1)
          this.cardAction('重试', '重新加载应用列表', this.onRetry)
        }
        .width('100%')
      }
    }
    .width('100%')
    .alignItems(HorizontalAlign.Start)
  }

  @Builder
  private cardAction(label: string, spokenLabel: string, action: () => void) {
    Button(label, { type: ButtonType.Normal })
      .accessibilityText(spokenLabel)
      .fontColor(ACCENT)
      .fontSize(13)
      .padding({ left: 10, right: 10 })
      .height(38)
      .backgroundColor(PANEL)
      .borderRadius(8)
      .onClick(action)
  }

  @Builder
  private selectedRow(card: WorkspaceCard, index: number) {
    Column({ space: 8 }) {
      Row({ space: 8 }) {
        Text(card.targets.map((target: AppTarget) => target.label).join(' · '))
          .fontColor(TEXT)
          .fontSize(15)
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .layoutWeight(1)
        if (index === 0) {
          Text('主卡')
            .fontColor(ACCENT)
            .fontSize(13)
        }
      }
      .width('100%')
      Row({ space: 6 }) {
        if (index > 0) {
          this.cardAction('设为主卡', '设为主卡', () => {
            this.workspace = promoteCard(this.workspace, card.id);
          })
        }
        if (index > 1) {
          this.cardAction('上移', '上移卡片', () => this.moveCard(index, -1))
        }
        if (index > 0 && index < this.workspace.cards.length - 1) {
          this.cardAction('下移', '下移卡片', () => this.moveCard(index, 1))
        }
        this.cardAction('移除', '移除卡片', () => {
          this.workspace = withRemovedCard(this.workspace, card.id);
        })
      }
      .width('100%')
    }
    .alignItems(HorizontalAlign.Start)
    .padding(10)
    .width('100%')
    .backgroundColor(SURFACE)
    .borderRadius(10)
  }

  @Builder
  private nameField() {
    Column({ space: 10 }) {
      this.sectionTitle('组合名称')
      TextInput({ placeholder: '例如：日常办公', text: this.name })
        .accessibilityText('组合名称')
        .maxLength(80)
        .fontColor(TEXT)
        .placeholderColor(MUTED)
        .backgroundColor(SURFACE)
        .borderRadius(10)
        .onChange((value: string) => this.name = value)
    }
    .padding(14)
    .width('100%')
    .backgroundColor(PANEL)
    .borderRadius(14)
  }

  @Builder
  private cardOrder() {
    Column({ space: 10 }) {
      this.sectionTitle('卡片顺序')
      if (this.workspace.cards.length === 0) {
        Text('从上方选择应用。')
          .fontColor(MUTED)
          .fontSize(14)
          .width('100%')
      }
      ForEach(this.workspace.cards, (card: WorkspaceCard, index: number) => {
        this.selectedRow(card, index)
      }, (card: WorkspaceCard, index: number) => card.id + ':' + index.toString())
    }
    .padding(14)
    .width('100%')
    .backgroundColor(PANEL)
    .borderRadius(14)
  }

  build() {
    Column() {
      this.heading()
      Scroll() {
        Column({ space: 16 }) {
          this.nameField()
          this.appSelection()
          this.cardOrder()
        }
        .width('100%')
        .constraintSize({ maxWidth: 680 })
        .padding({ left: 20, right: 20, bottom: 16 })
      }
      .width('100%')
      .layoutWeight(1)
      .align(Alignment.Top)
      .scrollBar(BarState.Auto)
      Button('保存组合', { type: ButtonType.Normal })
        .fontColor(ACCENT_INK)
        .fontSize(15)
        .fontWeight(FontWeight.Medium)
        .width('100%')
        .constraintSize({ maxWidth: 640 })
        .height(46)
        .margin({ left: 20, right: 20, top: 8, bottom: 16 })
        .borderRadius(11)
        .backgroundColor(ACCENT)
        .enabled(isWorkspaceName(this.name) && this.workspace.cards.length > 0)
        .onClick(() => this.save())
    }
    .width('100%')
    .height('100%')
    .backgroundColor(BACKDROP)
  }
}
