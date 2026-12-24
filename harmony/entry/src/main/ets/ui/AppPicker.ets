import { AppTarget, targetKey } from '../model/Workspace';
import { ACCENT, ACCENT_INK, BORDER, ERROR, MUTED, PANEL, SURFACE, TEXT } from './WorkbenchTheme';

@Component
export struct AppPicker {
  @Prop entries: AppTarget[] = [];
  @Prop selectedKeys: string[] = [];
  @Prop multiple: boolean = false;
  @Prop loading: boolean = false;
  @Prop failed: boolean = false;
  onPick: (target: AppTarget) => void = () => {};
  onClose: () => void = () => {};
  onRetry: () => void = () => {};
  @State private query: string = '';

  private visibleEntries(): AppTarget[] {
    const search = this.query.trim().toLowerCase();
    return search.length === 0 ? this.entries : this.entries.filter((entry: AppTarget): boolean =>
      entry.label.toLowerCase().includes(search)
    );
  }

  private rowAction(entry: AppTarget): string {
    if (this.selectedKeys.includes(targetKey(entry))) {
      return this.multiple ? '已选' : '已加入';
    }
    return this.multiple ? '选择' : '打开';
  }

  private rowAccessibility(entry: AppTarget): string {
    if (this.selectedKeys.includes(targetKey(entry))) {
      return entry.label + (this.multiple ? '，已选，点击取消' : '，已加入，点击打开');
    }
    return entry.label + (this.multiple ? '，点击选择' : '，点击打开');
  }

  @Builder
  private entryRow(entry: AppTarget) {
    Button({ type: ButtonType.Normal }) {
      Row({ space: 12 }) {
        Text(entry.label.substring(0, 1))
          .width(32).height(32)
          .textAlign(TextAlign.Center).fontSize(15).fontWeight(FontWeight.Bold)
          .fontColor(ACCENT).backgroundColor('#203C4B').borderRadius(8)
        Text(entry.label)
          .fontColor(TEXT)
          .fontSize(15)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .layoutWeight(1)
        Text(this.rowAction(entry))
          .fontColor(this.selectedKeys.includes(targetKey(entry)) ? ACCENT_INK : ACCENT)
          .fontSize(12)
          .fontWeight(FontWeight.Medium)
          .padding({ left: 8, right: 8, top: 4, bottom: 4 })
          .backgroundColor(this.selectedKeys.includes(targetKey(entry)) ? ACCENT : Color.Transparent)
          .borderRadius(6)
      }
      .width('100%')
    }
    .width('100%')
    .height(48)
    .padding({ left: 12, right: 12 })
    .backgroundColor(SURFACE)
    .borderRadius(10)
    .accessibilityText(this.rowAccessibility(entry))
    .onClick(() => this.onPick(entry))
  }

  @Builder
  private status() {
    if (this.loading) {
      Row({ space: 8 }) {
        LoadingProgress().width(18).height(18).color(ACCENT)
        Text('正在加载可选应用').fontSize(13).fontColor(MUTED)
      }
      .width('100%')
      .padding({ top: 12, bottom: 12 })
      .justifyContent(FlexAlign.Center)
    } else if (this.failed) {
      Row({ space: 8 }) {
        Text('应用列表暂时无法读取')
          .fontSize(13)
          .fontColor(ERROR)
          .layoutWeight(1)
        Button('重试', { type: ButtonType.Normal })
          .fontSize(13)
          .fontColor(ACCENT)
          .height(40)
          .backgroundColor(SURFACE)
          .borderRadius(8)
          .onClick(() => this.onRetry())
      }
      .width('100%')
      .padding({ top: 6, bottom: 6 })
    } else if (this.visibleEntries().length === 0) {
      Text(this.query.trim().length > 0 ? '未找到匹配的应用' : '暂无可选应用')
        .width('100%')
        .padding({ top: 20, bottom: 20 })
        .fontSize(14)
        .fontColor(MUTED)
        .textAlign(TextAlign.Center)
    }
  }

  build() {
    Column({ space: 12 }) {
      Row({ space: 8 }) {
        Text(this.multiple ? '选择组合应用' : '添加应用')
          .fontSize(19)
          .fontWeight(FontWeight.Medium)
          .fontColor(TEXT)
          .layoutWeight(1)
        Button('关闭', { type: ButtonType.Normal })
          .fontSize(14)
          .fontColor(TEXT)
          .padding({ left: 12, right: 12 })
          .height(40)
          .backgroundColor(SURFACE)
          .borderRadius(8)
          .accessibilityText('关闭应用选择器')
          .onClick(() => this.onClose())
      }
      .width('100%')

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
        .onChange((value: string) => { this.query = value; })

      Scroll() {
        Column({ space: 8 }) {
          ForEach(this.visibleEntries(), (entry: AppTarget) => {
            this.entryRow(entry);
          }, (entry: AppTarget): string => targetKey(entry))
          this.status();
        }
        .width('100%')
      }
      .align(Alignment.Top)
      .width('100%')
      .layoutWeight(1)
      .scrollBar(BarState.Auto)
    }
    .width('100%')
    .height('100%')
    .padding(16)
    .backgroundColor(PANEL)
    .border({ width: 1, color: BORDER })
    .borderRadius(18)
  }
}
