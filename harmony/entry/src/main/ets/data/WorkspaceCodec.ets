import {
  CARD_MODES, CURRENT_ID, copyLibrary, isAppBundleName, isLaunchLink, isWorkspaceName, targetKey
} from '../model/Workspace';
import type { AppTarget, Workspace, WorkspaceCard, WorkspaceLibrary, WorkspaceStyle } from '../model/Workspace';

const LINK_ONLY_SCHEMA: number = 1;
const SCHEMA: number = 2;

interface WorkspaceFile {
  schema: number;
  current: Workspace;
  saved: Workspace[];
}

function validId(value: string): boolean {
  return typeof value === 'string' && value.length > 0 && value.length <= 128 && value === value.trim();
}

function validStyle(style: WorkspaceStyle): boolean {
  return !!style && CARD_MODES.includes(style.cardMode) &&
    typeof style.background === 'string' && /^#[0-9a-f]{6}$/i.test(style.background);
}

function validTarget(target: AppTarget, schema: number): boolean {
  if (target.kind === 'link') {
    return isLaunchLink(target.url) && (schema === LINK_ONLY_SCHEMA || target.bundleName === undefined);
  }
  return schema === SCHEMA && target.kind === 'app' && target.url === '' && isAppBundleName(target.bundleName);
}

function validateWorkspace(workspace: Workspace, schema: number): void {
  if (!workspace || !validId(workspace.id) || !isWorkspaceName(workspace.name) ||
    !validStyle(workspace.style) || !Array.isArray(workspace.cards)) {
    throw new Error('工作台内容不完整');
  }
  const cardIds: Set<string> = new Set<string>();
  const targetIds: Set<string> = new Set<string>();
  const targetKeys: Set<string> = new Set<string>();
  workspace.cards.forEach((card: WorkspaceCard): void => {
    if (!card || !validId(card.id) || cardIds.has(card.id) ||
      !Array.isArray(card.targets) || card.targets.length === 0) {
      throw new Error('工作台包含无效卡片');
    }
    cardIds.add(card.id);
    card.targets.forEach((target: AppTarget): void => {
      if (!target || !validId(target.id) || targetIds.has(target.id) ||
        !isWorkspaceName(target.label) || !validTarget(target, schema)) {
        throw new Error('工作台包含无效入口');
      }
      const key = targetKey(target);
      if (targetKeys.has(key)) {
        throw new Error('工作台包含重复入口');
      }
      targetIds.add(target.id);
      targetKeys.add(key);
    });
  });
}

function validateLibrary(library: WorkspaceLibrary, schema: number): void {
  if (!library || !library.current || library.current.id !== CURRENT_ID || !Array.isArray(library.saved)) {
    throw new Error('工作台配置不完整');
  }
  validateWorkspace(library.current, schema);
  const ids: Set<string> = new Set<string>();
  ids.add(CURRENT_ID);
  library.saved.forEach((workspace: Workspace): void => {
    validateWorkspace(workspace, schema);
    if (ids.has(workspace.id)) {
      throw new Error('应用组合编号重复');
    }
    ids.add(workspace.id);
  });
}

export function decodeWorkspace(contents: string): WorkspaceLibrary {
  let data: WorkspaceFile;
  try {
    data = JSON.parse(contents) as WorkspaceFile;
  } catch (_) {
    throw new Error('工作台配置无法读取');
  }
  if (data && data.schema > SCHEMA) {
    throw new Error('工作台配置来自更新版本');
  }
  if (!data || (data.schema !== LINK_ONLY_SCHEMA && data.schema !== SCHEMA)) {
    throw new Error('工作台配置版本无效');
  }
  const library: WorkspaceLibrary = { current: data.current, saved: data.saved };
  validateLibrary(library, data.schema);
  return copyLibrary(library);
}

export function encodeWorkspace(library: WorkspaceLibrary): string {
  validateLibrary(library, SCHEMA);
  const snapshot = copyLibrary(library);
  const data: WorkspaceFile = { schema: SCHEMA, current: snapshot.current, saved: snapshot.saved };
  return JSON.stringify(data);
}
