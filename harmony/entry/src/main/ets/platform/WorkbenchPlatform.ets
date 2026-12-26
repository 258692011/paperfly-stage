import { common } from '@kit.AbilityKit';
import { window } from '@kit.ArkUI';
import { BusinessError } from '@kit.BasicServicesKit';
import type { AppTarget } from '../model/Workspace';
import { AppCatalog } from './AppCatalog';

export class WorkbenchPlatform {
  private static mainWindow?: window.Window;

  static attach(mainWindow: window.Window): void {
    WorkbenchPlatform.mainWindow = mainWindow;
  }

  static detach(): void {
    WorkbenchPlatform.mainWindow = undefined;
  }

  static async setFullscreen(fullscreen: boolean): Promise<void> {
    const mainWindow = WorkbenchPlatform.mainWindow;
    if (!mainWindow) {
      throw new Error('工作台窗口尚未就绪');
    }
    try {
      await mainWindow.setWindowSystemBarEnable(fullscreen ? [] : ['status', 'navigation']);
      await mainWindow.setWindowLayoutFullScreen(fullscreen);
    } catch (error) {
      try {
        await mainWindow.setWindowSystemBarEnable(fullscreen ? ['status', 'navigation'] : []);
      } catch (restoreError) {
        throw new Error('无法恢复工作台系统栏');
      }
      throw new Error('无法调整工作台窗口');
    }
  }

  static async openTarget(context: common.UIAbilityContext, target: AppTarget): Promise<void> {
    if (target.kind === 'app') {
      const want = AppCatalog.launchWant(target);
      try {
        await context.startAbility(want);
      } catch (error) {
        const code = (error as BusinessError).code;
        if (code === 16000019 || code === 16000001) {
          throw new Error('当前设备找不到这个应用的可用入口');
        }
        throw new Error(code ? `系统未能打开此应用（${code}）` : '系统未能打开此应用');
      }
      return;
    }
    try {
      await context.openLink(target.url, { appLinkingOnly: false });
    } catch (error) {
      const code = (error as BusinessError).code;
      if (code === 16000019 || code === 16000001) {
        throw new Error('找不到可以打开此链接的应用');
      }
      if (code === 16000053) {
        throw new Error('请回到工作台后重试');
      }
      throw new Error(code ? `系统未能打开此链接（${code}）` : '系统未能打开此链接');
    }
  }
}
