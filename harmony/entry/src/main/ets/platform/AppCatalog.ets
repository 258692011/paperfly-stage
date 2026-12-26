import { bundleManager, Want } from '@kit.AbilityKit';
import { deviceInfo } from '@kit.BasicServicesKit';
import { AppTarget, createAppTarget } from '../model/Workspace';

interface SupportedApp {
  label: string;
  bundleName: string;
  action: string;
  url: string;
}

const HOME: string = 'action.system.home';
const VIEW_DATA: string = 'ohos.want.action.viewData';

const SUPPORTED_APPS: SupportedApp[] = [
  { label: '华为浏览器', bundleName: 'com.huawei.hmos.browser', action: 'ohos.want.action.home', url: '' },
  { label: '备忘录', bundleName: 'com.huawei.hmos.notepad', action: HOME, url: '' },
  { label: '日历', bundleName: 'com.huawei.hmos.calendar', action: HOME, url: '' },
  { label: '计算器', bundleName: 'com.huawei.hmos.calculator', action: HOME, url: '' },
  { label: '微信', bundleName: 'com.tencent.wechat', action: VIEW_DATA, url: 'weixin:///' },
  { label: '哔哩哔哩', bundleName: 'yylx.danmaku.bili', action: VIEW_DATA, url: 'bilibili://home' },
  { label: '淘宝', bundleName: 'com.taobao.taobao4hmos', action: VIEW_DATA, url: 'taobao:///' },
  { label: '闲鱼', bundleName: 'com.taobao.idlefish4ohos', action: VIEW_DATA, url: 'fleamarket:///' }
];

export class AppCatalog {
  static load(): Promise<AppTarget[]> {
    return new Promise<AppTarget[]>((resolve, reject) => {
      setTimeout(() => {
        const entries: AppTarget[] = [];
        const isHuawei: boolean = deviceInfo.manufacture.toLowerCase() === 'huawei';
        let attempted = 0;
        let failed = 0;
        for (const app of SUPPORTED_APPS) {
          if (app.url.length === 0) {
            if (isHuawei) {
              entries.push(createAppTarget(app.label, app.bundleName));
            }
            continue;
          }
          attempted += 1;
          try {
            if (bundleManager.canOpenLink(app.url)) {
              entries.push(createAppTarget(app.label, app.bundleName));
            }
          } catch (_) {
            failed += 1;
          }
        }
        if (entries.length === 0 && attempted > 0 && failed === attempted) {
          reject(new Error('应用列表暂时无法读取'));
        } else {
          resolve(entries);
        }
      }, 0);
    });
  }

  static launchWant(target: AppTarget): Want {
    const app = SUPPORTED_APPS.find((entry: SupportedApp): boolean => entry.bundleName === target.bundleName);
    if (!app) {
      throw new Error('这个应用暂时没有可用的打开方式');
    }
    if (app.url.length > 0) {
      return { bundleName: app.bundleName, action: app.action, uri: app.url };
    }
    return { bundleName: app.bundleName, action: app.action, entities: ['entity.system.home'] };
  }
}
