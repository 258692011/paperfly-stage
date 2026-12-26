import { copyLibrary, emptyLibrary } from '../model/Workspace';
import type { WorkspaceLibrary } from '../model/Workspace';
import { decodeWorkspace, encodeWorkspace } from './WorkspaceCodec';

export interface WorkspaceStorage {
  read(): Promise<string | undefined>;
  write(contents: string): Promise<void>;
}

export class WorkspaceRepository {
  private pending: Promise<void> = Promise.resolve();
  private library: WorkspaceLibrary | undefined = undefined;
  private committed: string | undefined = undefined;
  private storage: WorkspaceStorage;

  constructor(storage: WorkspaceStorage) {
    this.storage = storage;
  }

  load(): Promise<WorkspaceLibrary> {
    const operation = this.pending.then(async (): Promise<WorkspaceLibrary> => {
      return copyLibrary(await this.loadInternal());
    });
    this.advance(operation);
    return operation;
  }

  async save(library: WorkspaceLibrary): Promise<void> {
    // Snapshot before the operation is queued, so later UI edits cannot modify this save.
    const encoded = encodeWorkspace(library);
    const operation = this.pending.then(async (): Promise<void> => {
      // An unreadable or future file always blocks overwriting, including an initial save.
      await this.loadInternal();
      if (encoded !== this.committed) {
        await this.storage.write(encoded);
        this.committed = encoded;
        this.library = decodeWorkspace(encoded);
      }
    });
    this.advance(operation);
    return operation;
  }

  private advance<T>(operation: Promise<T>): void {
    // A failed operation rejects its caller and releases the next queued operation.
    this.pending = operation.then((): void => {}, (): void => {});
  }

  private async loadInternal(): Promise<WorkspaceLibrary> {
    if (this.library) {
      return this.library;
    }
    const contents = await this.storage.read();
    const library = contents === undefined ? emptyLibrary() : decodeWorkspace(contents);
    // Compare normalized snapshots so loading an older file leaves its bytes alone until an edit.
    this.committed = contents === undefined ? undefined : encodeWorkspace(library);
    this.library = library;
    return library;
  }
}
