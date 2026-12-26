import { common } from '@kit.AbilityKit';
import { util } from '@kit.ArkTS';
import { BusinessError } from '@kit.BasicServicesKit';
import { fileIo } from '@kit.CoreFileKit';
import { WorkspaceRepository } from './WorkspaceRepository';
import type { WorkspaceStorage } from './WorkspaceRepository';

const NO_SUCH_FILE: number = 13900002;

class PrivateWorkspaceFile implements WorkspaceStorage {
  private path: string;

  constructor(path: string) {
    this.path = path;
  }

  async read(): Promise<string | undefined> {
    try {
      return await fileIo.readText(this.path);
    } catch (error) {
      if ((error as BusinessError).code === NO_SUCH_FILE) {
        return undefined;
      }
      throw new Error('无法访问工作台配置');
    }
  }

  async write(contents: string): Promise<void> {
    const temporary = this.path + '.pending';
    try {
      const file = await fileIo.open(temporary,
        fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC);
      try {
        const bytes: Uint8Array = new util.TextEncoder().encodeInto(contents);
        let offset = 0;
        while (offset < bytes.length) {
          const written = await fileIo.write(file.fd, bytes.slice(offset).buffer as ArrayBuffer);
          if (written <= 0) {
            throw new Error('工作台配置写入不完整');
          }
          offset += written;
        }
        await fileIo.fsync(file.fd);
      } finally {
        await fileIo.close(file);
      }
      await fileIo.rename(temporary, this.path);
    } catch (_) {
      try {
        await fileIo.unlink(temporary);
      } catch (_) {
        // A missing temporary file has no effect on the previous committed file.
      }
      throw new Error('工作台配置保存失败，请重试');
    }
  }
}

export class WorkspaceStore extends WorkspaceRepository {
  constructor(context: common.UIAbilityContext) {
    super(new PrivateWorkspaceFile(context.filesDir + '/workspaces.json'));
  }
}
