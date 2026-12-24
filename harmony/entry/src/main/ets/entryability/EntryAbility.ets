import { UIAbility } from '@kit.AbilityKit';
import { window } from '@kit.ArkUI';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { WorkbenchPlatform } from '../platform/WorkbenchPlatform';

export default class EntryAbility extends UIAbility {
  async onWindowStageCreate(stage: window.WindowStage): Promise<void> {
    try {
      const mainWindow = stage.getMainWindowSync();
      WorkbenchPlatform.attach(mainWindow);
      await mainWindow.setWindowSystemBarProperties({
        statusBarColor: '#0B1320',
        statusBarContentColor: '#F1F6FA',
        navigationBarColor: '#0B1320',
        navigationBarContentColor: '#F1F6FA'
      });
    } catch (error) {
      hilog.warn(0x0000, 'OpenWorkbench', 'Could not style system bars');
    }
    try {
      await stage.loadContent('pages/Index');
    } catch (error) {
      hilog.error(0x0000, 'OpenWorkbench', 'Could not load the workbench page');
    }
  }

  onWindowStageDestroy(): void {
    WorkbenchPlatform.detach();
  }
}
