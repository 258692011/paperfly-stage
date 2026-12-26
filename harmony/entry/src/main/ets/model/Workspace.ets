export type CardMode = 'default' | 'compact' | 'icons';

export const CARD_MODES: CardMode[] = ['default', 'compact', 'icons'];
export const BACKGROUNDS: string[] = ['#0B1320', '#10201F', '#1A192B', '#262019'];
export const CURRENT_ID: string = 'current';

export interface AppTarget {
  id: string;
  label: string;
  kind: 'link' | 'app';
  url: string;
  bundleName?: string;
}

export interface WorkspaceCard {
  id: string;
  targets: AppTarget[];
}

export interface WorkspaceStyle {
  cardMode: CardMode;
  background: string;
}

export interface Workspace {
  id: string;
  name: string;
  cards: WorkspaceCard[];
  style: WorkspaceStyle;
}

export interface WorkspaceLibrary {
  current: Workspace;
  saved: Workspace[];
}

const BLOCKED_SCHEMES: string[] = [
  'about', 'blob', 'chrome', 'content', 'data', 'datashare', 'file', 'http', 'intent',
  'javascript', 'resource', 'view-source', 'ws', 'wss'
];

// Identifiers are local persistence keys. They do not authorize access.
let nextId: number = 0;

function newId(): string {
  nextId += 1;
  const random = Math.floor(Math.random() * Number.MAX_SAFE_INTEGER);
  return `${Date.now().toString(36)}-${random.toString(36)}-${nextId.toString(36)}`;
}

export function isWorkspaceName(value: string): boolean {
  return typeof value === 'string' && value.trim().length > 0 && value.length <= 80;
}

export function isLaunchLink(value: string): boolean {
  if (typeof value !== 'string' || value.length > 2048 ||
    /[\s\\\u0000-\u001f\u007f]/.test(value)) {
    return false;
  }
  const match = /^([a-z][a-z0-9+.-]*):\/\/(.+)$/i.exec(value);
  if (!match) {
    return false;
  }
  const scheme = match[1].toLowerCase();
  if (BLOCKED_SCHEMES.includes(scheme)) {
    return false;
  }
  if (scheme === 'https') {
    const authority = match[2].split(/[/?#]/, 1)[0];
    return /^(?:\[[0-9a-f:.]+\]|[^:@\[\]<>%]+)(?::[0-9]{1,5})?$/i.test(authority);
  }
  return true;
}

export function createLinkTarget(label: string, url: string): AppTarget {
  const cleanLabel = label.trim();
  const cleanUrl = url.trim();
  if (!isWorkspaceName(cleanLabel)) {
    throw new Error('请输入 1–80 字的入口名称');
  }
  if (!isLaunchLink(cleanUrl)) {
    throw new Error('请输入有效的 HTTPS 链接或应用深链（如 app://path）');
  }
  return { id: newId(), label: cleanLabel, kind: 'link', url: cleanUrl };
}

export function isAppBundleName(value: string | undefined): boolean {
  return typeof value === 'string' && value.length >= 7 && value.length <= 128 &&
    /^[A-Za-z](?:[A-Za-z0-9_]*[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9_]*[A-Za-z0-9])?){2,}$/.test(value);
}

export function createAppTarget(label: string, bundleName: string): AppTarget {
  const cleanLabel = label.trim();
  if (!isWorkspaceName(cleanLabel) || !isAppBundleName(bundleName)) {
    throw new Error('应用入口信息无效');
  }
  return { id: newId(), label: cleanLabel, kind: 'app', url: '', bundleName: bundleName };
}

export function targetKey(target: AppTarget): string {
  return target.kind === 'app' ? 'app:' + target.bundleName : 'link:' + target.url;
}

export function createCard(target: AppTarget): WorkspaceCard {
  return { id: newId(), targets: [copyTarget(target)] };
}

export function createWorkspace(name: string): Workspace {
  const cleanName = name.trim();
  if (cleanName.length > 80) {
    throw new Error('组合名称最多 80 字');
  }
  return {
    id: newId(),
    name: cleanName,
    cards: [],
    style: { cardMode: 'default', background: BACKGROUNDS[0] }
  };
}

export function emptyLibrary(): WorkspaceLibrary {
  return { current: copyWorkspace(createWorkspace('当前工作台'), CURRENT_ID), saved: [] };
}

function copyTarget(target: AppTarget): AppTarget {
  if (target.kind === 'app') {
    return { id: target.id, label: target.label, kind: 'app', url: target.url, bundleName: target.bundleName };
  }
  return { id: target.id, label: target.label, kind: 'link', url: target.url };
}

export function copyWorkspace(workspace: Workspace, id: string = workspace.id): Workspace {
  return {
    id: id,
    name: workspace.name,
    cards: workspace.cards.map((card: WorkspaceCard): WorkspaceCard => {
      return { id: card.id, targets: card.targets.map(copyTarget) };
    }),
    style: { cardMode: workspace.style.cardMode, background: workspace.style.background }
  };
}

export function copyLibrary(library: WorkspaceLibrary): WorkspaceLibrary {
  return { current: copyWorkspace(library.current), saved: library.saved.map(
    (workspace: Workspace): Workspace => copyWorkspace(workspace)
  ) };
}

export function promoteCard(workspace: Workspace, id: string): Workspace {
  const index = workspace.cards.findIndex((card: WorkspaceCard): boolean => card.id === id);
  if (index <= 0) {
    return workspace;
  }
  const result = copyWorkspace(workspace);
  const previous = result.cards[0];
  result.cards[0] = result.cards[index];
  result.cards[index] = previous;
  return result;
}

export function withTarget(workspace: Workspace, target: AppTarget): Workspace {
  const key = targetKey(target);
  const existing = workspace.cards.find((card: WorkspaceCard): boolean =>
    card.targets.some((member: AppTarget): boolean => targetKey(member) === key)
  );
  if (existing) {
    return promoteCard(workspace, existing.id);
  }
  const result = copyWorkspace(workspace);
  const newCard = createCard(target);
  result.cards.push(newCard);
  return promoteCard(result, newCard.id);
}

export function withRemovedCard(workspace: Workspace, id: string): Workspace {
  const result = copyWorkspace(workspace);
  result.cards = result.cards.filter((card: WorkspaceCard): boolean => card.id !== id);
  return result;
}

export function saveCombination(library: WorkspaceLibrary, workspace: Workspace): WorkspaceLibrary {
  const result = copyLibrary(library);
  result.saved.push(copyWorkspace(workspace, newId()));
  return result;
}

function combinationIndex(library: WorkspaceLibrary, id: string): number {
  const index = library.saved.findIndex((workspace: Workspace): boolean => workspace.id === id);
  if (index < 0) {
    throw new Error('应用组合已移除');
  }
  return index;
}

export function replaceCombination(library: WorkspaceLibrary, id: string, workspace: Workspace): WorkspaceLibrary {
  const index = combinationIndex(library, id);
  const result = copyLibrary(library);
  result.saved[index] = copyWorkspace(workspace, id);
  return result;
}

export function removeCombination(library: WorkspaceLibrary, id: string): WorkspaceLibrary {
  const index = combinationIndex(library, id);
  const result = copyLibrary(library);
  result.saved.splice(index, 1);
  return result;
}

export function activateCombination(library: WorkspaceLibrary, id: string): WorkspaceLibrary {
  const index = combinationIndex(library, id);
  const result = copyLibrary(library);
  result.current = copyWorkspace(library.saved[index], CURRENT_ID);
  return result;
}
