import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { registerHooks, stripTypeScriptTypes } from 'node:module';
import test from 'node:test';

// The pure ArkTS model and repository use only erasable TypeScript on the host.
registerHooks({
  resolve(specifier, context, nextResolve) {
    if (specifier.startsWith('.') && context.parentURL?.endsWith('.ets')) {
      return nextResolve(`${specifier}.ets`, context);
    }
    return nextResolve(specifier, context);
  },
  load(url, context, nextLoad) {
    if (!url.endsWith('.ets')) {
      return nextLoad(url, context);
    }
    const source = readFileSync(new URL(url), 'utf8');
    return { format: 'module', shortCircuit: true, source: stripTypeScriptTypes(source) };
  }
});

const model = await import('../entry/src/main/ets/model/Workspace.ets');
const { decodeWorkspace, encodeWorkspace } = await import('../entry/src/main/ets/data/WorkspaceCodec.ets');
const { WorkspaceRepository } = await import('../entry/src/main/ets/data/WorkspaceRepository.ets');

function link(label, url = `https://example.org/${label}`) {
  return model.createLinkTarget(label, url);
}

function memoryStorage(contents) {
  return {
    contents,
    attempts: 0,
    failNextWrite: false,
    async read() {
      return this.contents;
    },
    async write(next) {
      this.attempts++;
      if (this.failNextWrite) {
        this.failNextWrite = false;
        throw new Error('write failed');
      }
      this.contents = next;
    }
  };
}

test('adding swaps in the new primary and selecting the same target keeps its ID', () => {
  let current = model.emptyLibrary().current;
  current = model.withTarget(current, link('A'));
  current = model.withTarget(current, link('B'));
  const previousPrimary = current.cards[0];
  const previousSide = current.cards[1];
  current = model.withTarget(current, link('C'));
  assert.deepEqual(current.cards.map(card => card.targets[0].label), ['C', 'A', 'B']);
  assert.equal(current.cards[1].id, previousSide.id);
  assert.equal(current.cards[2].id, previousPrimary.id);

  current = model.withTarget(current, link('Rename attempt', previousPrimary.targets[0].url));
  assert.equal(current.cards.length, 3);
  assert.deepEqual(current.cards[0], previousPrimary);
});

test('saved combinations isolate drafts and preserve nested card and target identity', () => {
  const initial = model.emptyLibrary();
  initial.current.cards = [{
    id: 'multitarget',
    targets: [link('文档', 'https://example.org/docs'), link('聊天', 'workchat://inbox')]
  }, model.createCard(link('侧栏', 'https://example.org/side'))];
  const original = model.saveCombination(initial, initial.current);
  const recipe = original.saved[0];
  assert.notEqual(recipe.id, original.current.id);

  const activated = model.activateCombination(original, recipe.id);
  activated.current = model.promoteCard(activated.current, recipe.cards[1].id);
  activated.current.cards[1].targets[0].label = '当前改名';
  activated.current.style.cardMode = 'icons';

  const reopened = decodeWorkspace(encodeWorkspace(activated));
  assert.deepEqual(reopened.saved[0], recipe);
  assert.equal(reopened.current.id, model.CURRENT_ID);
  assert.equal(reopened.current.cards[1].id, 'multitarget');
  assert.equal(reopened.current.cards[1].targets[1].id, recipe.cards[0].targets[1].id);
  assert.equal(reopened.current.style.cardMode, 'icons');

  const renamed = model.copyWorkspace(recipe);
  renamed.name = '新组合名称';
  const updated = model.replaceCombination(reopened, recipe.id, renamed);
  assert.equal(updated.saved[0].id, recipe.id);
  assert.equal(updated.saved[0].name, renamed.name);
  assert.deepEqual(updated.current, reopened.current);
  assert.deepEqual(model.removeCombination(updated, recipe.id).current, reopened.current);
});

test('target validation accepts public HTTPS and deep links and rejects unsafe URI kinds', () => {
  assert.equal(model.createLinkTarget('  网页 ', '  https://example.org/a?b=1  ').label, '网页');
  assert.equal(model.createLinkTarget('入口', 'workchat://inbox?foo=1').url, 'workchat://inbox?foo=1');
  for (const url of ['file:///local', 'javascript://script', 'data://test',
    'intent://target', 'content://private', 'http://example.org', 'https://', 'https://?query',
    'https://user:password@example.org', 'https://example.org/white space', 'https://example.org/\\local']) {
    assert.throws(() => model.createLinkTarget('入口', url), /HTTPS/);
  }
  assert.throws(() => model.createLinkTarget('', 'https://example.org'), /入口名称/);
});

test('native apps deduplicate by bundle and remain distinct from links and other apps', () => {
  const library = model.emptyLibrary();
  const calendar = model.createAppTarget('日历', 'com.example.calendar');
  const notepad = model.createAppTarget('笔记', 'com.example.notepad');
  const website = link('日历网页版', 'https://example.org/calendar');

  library.current = model.withTarget(library.current, calendar);
  const initialCalendarCard = library.current.cards[0];
  library.current = model.withTarget(library.current, notepad);
  library.current = model.withTarget(library.current, website);
  library.current = model.withTarget(library.current, model.createAppTarget('新名称', calendar.bundleName));

  assert.equal(library.current.cards.length, 3);
  assert.deepEqual(library.current.cards[0], initialCalendarCard);
  assert.equal(model.targetKey(calendar), 'app:com.example.calendar');
  assert.equal(model.targetKey(website), 'link:https://example.org/calendar');
  assert.deepEqual(decodeWorkspace(encodeWorkspace(library)), library);
  assert.throws(() => model.createAppTarget('无效', 'com..calendar'), /应用入口信息无效/);
  assert.throws(() => model.createAppTarget('无效', 'https://example.org'), /应用入口信息无效/);
});

test('schema 1 migration preserves old links and identities and retries an atomic first edit', async () => {
  const current = {
    id: model.CURRENT_ID,
    name: '旧工作台',
    cards: [{
      id: 'current-legacy-card',
      targets: [
        { id: 'legacy-site', label: '网页', kind: 'link', url: 'https://example.org' },
        { id: 'legacy-app-link', label: '旧深链', kind: 'link', url: 'oldapp://work' }
      ]
    }],
    style: { cardMode: 'compact', background: '#10201F' }
  };
  const saved = [{ ...current, id: 'legacy-recipe', name: '旧组合' }];
  const original = JSON.stringify({ schema: 1, current, saved }, null, 2);
  const disk = memoryStorage(original);
  const store = new WorkspaceRepository(disk);
  const library = await store.load();
  assert.deepEqual(library, { current, saved });
  await store.save(library);
  assert.equal(disk.contents, original);
  assert.equal(disk.attempts, 0);

  const calendar = model.createAppTarget('暂不可用的日历', 'com.example.calendar');
  library.current = model.withTarget(library.current, calendar);
  disk.failNextWrite = true;
  await assert.rejects(store.save(library), /write failed/);
  assert.equal(disk.contents, original);
  assert.deepEqual(await store.load(), { current, saved });

  await store.save(library);
  assert.equal(JSON.parse(disk.contents).schema, 2);
  assert.equal(disk.attempts, 2);
  const reopened = await new WorkspaceRepository(disk).load();
  assert.deepEqual(reopened.current.cards[0].targets[0], calendar);
  assert.deepEqual(reopened.current.cards[1], current.cards[0]);
  assert.deepEqual(reopened.saved, saved);
});

test('schema 1 rejects newly encoded native targets and schema 2 rejects malformed targets', () => {
  const library = model.emptyLibrary();
  const calendar = model.createAppTarget('日历', 'com.example.calendar');
  library.current = model.withTarget(library.current, calendar);
  const encoded = JSON.parse(encodeWorkspace(library));
  assert.throws(() => decodeWorkspace(JSON.stringify({ ...encoded, schema: 1 })), /无效入口/);

  encoded.current.cards[0].targets[0].url = 'https://example.org';
  assert.throws(() => decodeWorkspace(JSON.stringify(encoded)), /无效入口/);
  encoded.current.cards[0].targets[0].url = '';
  delete encoded.current.cards[0].targets[0].bundleName;
  assert.throws(() => decodeWorkspace(JSON.stringify(encoded)), /无效入口/);

  const duplicate = model.createAppTarget('另一个名称', calendar.bundleName);
  library.current.cards.push(model.createCard(duplicate));
  assert.throws(() => encodeWorkspace(library), /重复入口/);
});

test('corrupted and future files remain unmodified even when save is called first', async () => {
  for (const contents of ['{', '', '{"schema":1,"current":null,"saved":[]}', '{"schema":3}']) {
    const disk = memoryStorage(contents);
    const store = new WorkspaceRepository(disk);
    await assert.rejects(store.save(model.emptyLibrary()), /工作台配置/);
    await assert.rejects(store.load(), /工作台配置/);
    assert.equal(disk.contents, contents);
    assert.equal(disk.attempts, 0);
  }
});

test('an unnamed combination can be edited and must be named before it can be stored', () => {
  const draft = model.createWorkspace('');
  assert.equal(draft.name, '');
  const library = model.saveCombination(model.emptyLibrary(), draft);
  assert.throws(() => encodeWorkspace(library), /工作台内容不完整/);
});

test('a failed write can be retried and only the successful snapshot is published', async () => {
  const initial = model.emptyLibrary();
  const disk = memoryStorage(encodeWorkspace(initial));
  const store = new WorkspaceRepository(disk);
  const draft = await store.load();
  draft.current = model.withTarget(draft.current, link('A'));
  disk.failNextWrite = true;
  await assert.rejects(store.save(draft), /write failed/);
  assert.deepEqual(await store.load(), initial);
  assert.equal(disk.contents, encodeWorkspace(initial));

  await store.save(draft);
  assert.equal(disk.attempts, 2);
  assert.deepEqual(await new WorkspaceRepository(disk).load(), draft);
});

test('queued writes commit in call order and own snapshots independent of caller changes', async () => {
  const disk = memoryStorage(undefined);
  const store = new WorkspaceRepository(disk);
  const draft = await store.load();
  draft.current = model.withTarget(draft.current, link('A'));
  const first = store.save(draft);
  draft.current = model.withTarget(draft.current, link('B'));
  const second = store.save(draft);
  draft.current.cards[0].targets[0].label = 'later edit';

  await Promise.all([first, second]);
  const opened = await new WorkspaceRepository(disk).load();
  assert.equal(disk.attempts, 2);
  assert.deepEqual(opened.current.cards.map(card => card.targets[0].label), ['B', 'A']);
});
