import test from 'node:test'
import assert from 'node:assert/strict'
import {
  HISTORY_KEY, HISTORY_LIMIT, HISTORY_TITLE_LENGTH, buildHistoryEntry, conversationTitle, createConversationId,
  filterHistory, groupHistory, historyGroup, loadHistory, loadSessionState, recoverMessages, saveHistory,
  saveSession, upsertHistory, type HistoryEntry, type StoredMessage,
} from '../src/public/rezeption/model.ts'
import { createConversationHistory } from '../src/public/rezeption/history.ts'

function memoryStorage() {
  const map = new Map<string, string>()
  return {
    map,
    storage: {
      getItem: (key: string) => map.get(key) ?? null,
      setItem: (key: string, value: string) => { map.set(key, value) },
      removeItem: (key: string) => { map.delete(key) },
      clear: () => map.clear(),
      key: () => null,
      get length() { return map.size },
    } as unknown as Storage,
  }
}

const user = (text: string): StoredMessage => ({ role: 'user', text, context: null })
const reply = (text: string, kind: 'CHAT' | 'EXAMS' = 'CHAT'): StoredMessage => ({
  role: 'assistant', text,
  response: kind === 'EXAMS'
    ? { kind, message: text, context: null, query: { typeIds: ['3'] }, total: 12, page: 1, size: 10, items: [] }
    : { kind, message: text, context: null },
})

test('history title uses first user question, collapses whitespace and truncates', () => {
  assert.equal(conversationTitle([user('  德国的   Goethe B1  ')]), '德国的 Goethe B1')
  assert.equal(conversationTitle([reply('请选择考试等级。'), user('B1')]), 'B1')
  assert.equal(conversationTitle([reply('你好')]), '')
  const long = 'x'.repeat(HISTORY_TITLE_LENGTH + 20)
  assert.equal(conversationTitle([user(long)]), 'x'.repeat(HISTORY_TITLE_LENGTH - 1) + '…')
})

test('history entries snapshot finished turns and close an interrupted tail as retryable', () => {
  const entries: HistoryEntry[] = []
  const first = buildHistoryEntry('a', [user('德国的 Goethe'), reply('请选择考试等级。')], 1000)
  assert.ok(first)
  assert.equal(first?.title, '德国的 Goethe')
  assert.equal(first?.updatedAt, 1000)
  // 重命名/更新时间不覆盖首次 createdAt 与既有标题。
  const later = buildHistoryEntry('a', [user('德国的 Goethe'), reply('请选择考试等级。'), user('B1'), reply('符合条件的场次如下。', 'EXAMS')], 2000, first!)
  assert.equal(later?.createdAt, 1000)
  assert.equal(later?.updatedAt, 2000)
  assert.equal(later?.title, '德国的 Goethe')
  assert.equal(later?.messages.length, 4)
  assert.ok(later?.messages[3]?.response?.query)
  // 提问后尚未收到回复：快照包含可重试占位，打开历史时与刷新恢复一致。
  const pending = buildHistoryEntry('b', [user('下个月考试')], 3000)
  assert.equal(pending?.messages.length, 2)
  assert.equal(pending?.messages[1]?.failed?.code, 'INTERRUPTED')
  assert.equal(pending?.messages[1]?.failed?.retryText, '下个月考试')
  // 只有助手占位、没有提问时不生成历史。
  assert.equal(buildHistoryEntry('c', [reply('你好')], 4000), null)
  assert.ok(upsertHistory(entries, first!).length === 1)
  assert.deepEqual(upsertHistory([first!, later!], first!).map(e => e.id), ['a'])
})

test('history orders by most recent update and enforces the entry limit', () => {
  const entries: HistoryEntry[] = []
  for (let i = 0; i < HISTORY_LIMIT + 5; i++) {
    entries.push({ id: 'e' + i, title: 'T' + i, createdAt: i, updatedAt: i, messages: [user('q' + i)] })
  }
  const limited = upsertHistory(entries, { id: 'latest', title: 'Newest', createdAt: 9999, updatedAt: 9999, messages: [user('newest')] })
  assert.equal(limited.length, HISTORY_LIMIT)
  assert.equal(limited[0]?.id, 'latest')
  assert.equal(limited.some(entry => entry.id === 'e0'), false)
})

test('history storage round-trips, tolerates corruption and deduplicates ids', () => {
  const { storage, map } = memoryStorage()
  const entry: HistoryEntry = {
    id: 'h1', title: '德国的 Goethe', createdAt: 100, updatedAt: 200,
    messages: [user('德国的 Goethe'), { ...reply('请选择考试等级。'), response: { kind: 'CLARIFY', message: '请选择考试等级。', context: { pending: 'LEVEL' }, field: 'LEVEL', options: [{ id: 7, name: 'B1' }] } }],
  }
  saveHistory(storage, [entry])
  assert.deepEqual(loadHistory(storage), [entry])
  saveHistory(storage, [])
  assert.equal(map.has(HISTORY_KEY), false)
  assert.deepEqual(loadHistory(storage), [])
  // 损坏 JSON、错误版本、重复 ID 与缺少字段的条目均被安全处理。
  map.set(HISTORY_KEY, '{bad')
  assert.deepEqual(loadHistory(storage), [])
  map.set(HISTORY_KEY, JSON.stringify({ version: 99, entries: [entry] }))
  assert.deepEqual(loadHistory(storage), [])
  map.set(HISTORY_KEY, JSON.stringify({ version: 1, entries: [
    entry, { ...entry, title: '重复' }, null, { id: 'x', title: 'no times', messages: [] },
    { id: 'y', title: 'no user', createdAt: 1, updatedAt: 1, messages: [reply('hi')] },
    { id: 'z', title: '', createdAt: 1, updatedAt: 1, messages: [user('提问')] },
  ] }))
  const loaded = loadHistory(storage)
  assert.deepEqual(loaded.map(e => e.id), ['h1', 'z'])
  assert.equal(loaded[1]?.title, '提问')
  assert.deepEqual(loadHistory(undefined), [])
  const failing = { getItem() { throw new Error('blocked') }, setItem() { throw new Error('quota') }, removeItem() { throw new Error('blocked') } } as unknown as Storage
  assert.deepEqual(loadHistory(failing), [])
  assert.doesNotThrow(() => saveHistory(failing, [entry]))
})

test('session state distinguishes legacy sessions and preserves the conversation id', () => {
  const { storage, map } = memoryStorage()
  // 旧版格式（version 1、无 id）标记为 legacy，以便首次加载时归入历史。
  map.set('examtracker.rezeption', JSON.stringify({ version: 1, messages: [user('德国的 Goethe')] }))
  const legacy = loadSessionState(storage)
  assert.equal(legacy.id, null)
  assert.equal(legacy.legacy, true)
  assert.equal(legacy.messages.length, 2)
  // 新格式的未归档对话（清空历史后的当前对话）不标记 legacy。
  map.set('examtracker.rezeption', JSON.stringify({ version: 2, messages: [user('继续聊')] }))
  const unarchived = loadSessionState(storage)
  assert.equal(unarchived.id, null)
  assert.equal(unarchived.legacy, false)
  saveSession(storage, [user('继续聊')], 'conv-1')
  assert.equal(loadSessionState(storage).id, 'conv-1')
  assert.equal(loadSessionState(storage).legacy, false)
  saveSession(storage, [], 'conv-1')
  assert.equal(map.has('examtracker.rezeption'), false)
})

test('history search matches title and conversation text, case-insensitively', () => {
  const entries: HistoryEntry[] = [
    { id: 'a', title: '德国的 Goethe', createdAt: 1, updatedAt: 3, messages: [user('德国的 Goethe'), reply('请选择考试等级。')] },
    { id: 'b', title: 'Goethe B1 in Germany', createdAt: 1, updatedAt: 2, messages: [user('Goethe B1 in Germany'), reply('符合条件的场次如下。')] },
    { id: 'c', title: '柏林考点', createdAt: 1, updatedAt: 1, messages: [user('柏林有哪些考点'), reply('已确认以下考点。')] },
  ]
  assert.equal(filterHistory(entries, '').length, 3)
  assert.deepEqual(filterHistory(entries, 'germany').map(e => e.id), ['b'])
  assert.deepEqual(filterHistory(entries, 'GOETHE').map(e => e.id), ['a', 'b'])
  assert.deepEqual(filterHistory(entries, '考点').map(e => e.id), ['c'])
  // 多词需同时命中（可跨标题、提问和回复）。
  assert.deepEqual(filterHistory(entries, 'goethe 等级').map(e => e.id), ['a'])
  assert.deepEqual(filterHistory(entries, '不存在的词').map(e => e.id), [])
})

test('history groups entries by local day: today, yesterday, earlier', () => {
  const now = new Date(2026, 11, 26, 13, 0, 0).getTime()
  const startToday = new Date(2026, 11, 26, 0, 0, 0).getTime()
  assert.equal(historyGroup(startToday, now), 'today')
  assert.equal(historyGroup(startToday - 1, now), 'yesterday')
  assert.equal(historyGroup(startToday - 24 * 3600 * 1000, now), 'yesterday')
  assert.equal(historyGroup(startToday - 24 * 3600 * 1000 - 1, now), 'earlier')
  const entries: HistoryEntry[] = [
    { id: 'old', title: 'old', createdAt: 0, updatedAt: startToday - 3 * 86400000, messages: [user('a')] },
    { id: 'y', title: 'y', createdAt: 0, updatedAt: startToday - 3600000, messages: [user('b')] },
    { id: 't1', title: 't1', createdAt: 0, updatedAt: startToday + 1000, messages: [user('c')] },
    { id: 't2', title: 't2', createdAt: 0, updatedAt: startToday + 2000, messages: [user('d')] },
  ]
  const groups = groupHistory(entries, '', now)
  assert.deepEqual(groups.map(g => [g.key, g.items.map(e => e.id)]), [
    ['today', ['t2', 't1']], ['yesterday', ['y']], ['earlier', ['old']],
  ])
  // 搜索后空分组不显示。
  const filtered = groupHistory(entries, 'old', now)
  assert.deepEqual(filtered.map(g => g.key), ['earlier'])
  assert.deepEqual(groupHistory([], '', now), [])
})

test('conversation history saves new chats, preserves old ones on startNew, and restores on open', () => {
  const { storage } = memoryStorage()
  let now = 1000
  const history = createConversationHistory(storage, () => now)
  assert.equal(history.entries.value.length, 0)
  assert.equal(history.currentId.value, null)

  // 第一段对话：提问、澄清、回答。
  history.messages.value.push(user('德国的 Goethe'))
  history.messages.value.push(reply('请选择考试等级。'))
  now += 100
  history.sync()
  const firstId = history.currentId.value
  assert.ok(firstId)
  assert.equal(history.entries.value.length, 1)
  assert.equal(history.entries.value[0]?.title, '德国的 Goethe')
  history.messages.value.push(user('B1'))
  history.messages.value.push(reply('符合条件的场次如下。', 'EXAMS'))
  now += 100
  history.sync()
  assert.equal(history.entries.value[0]?.messages.length, 4)
  // 历史快照保留卡片缓存与已显示数量，打开后可继续加载更多。
  assert.ok(history.entries.value[0]?.messages[3]?.response?.kind === 'EXAMS')

  // 新对话保留旧记录，并写入新会话。
  history.startNew()
  assert.equal(history.entries.value.length, 1)
  assert.equal(history.currentId.value, null)
  assert.equal(history.messages.value.length, 0)
  now += 100
  history.messages.value.push(user('柏林的考点'))
  history.messages.value.push(reply('已确认以下考点。'))
  history.sync()
  const secondId = history.currentId.value
  assert.notEqual(secondId, firstId)
  assert.deepEqual(history.entries.value.map(e => e.title), ['柏林的考点', '德国的 Goethe'])

  // 刷新后恢复当前对话与历史列表。
  const reloaded = createConversationHistory(storage, () => now)
  assert.equal(reloaded.entries.value.length, 2)
  assert.equal(reloaded.currentId.value, secondId)
  assert.deepEqual(reloaded.messages.value.map(m => m.text), ['柏林的考点', '已确认以下考点。'])

  // 打开旧对话：切换消息与当前编号，且不刷新该对话的更新时间/排序。
  const before = reloaded.entries.value.map(e => [e.id, e.updatedAt])
  assert.equal(reloaded.open(firstId!), true)
  assert.equal(reloaded.currentId.value, firstId)
  assert.deepEqual(reloaded.messages.value.map(m => m.text), ['德国的 Goethe', '请选择考试等级。', 'B1', '符合条件的场次如下。'])
  assert.deepEqual(reloaded.entries.value.map(e => [e.id, e.updatedAt]), before)
  assert.equal(reloaded.open('missing'), false)
  assert.equal(reloaded.currentId.value, firstId)
})

test('deleting or clearing history keeps the current conversation coherent', () => {
  const { storage, map } = memoryStorage()
  let now = 5000
  const history = createConversationHistory(storage, () => now)
  history.messages.value.push(user('第一段'))
  history.messages.value.push(reply('回复一'))
  history.sync()
  const first = history.currentId.value!
  now += 100
  history.startNew()
  history.messages.value.push(user('第二段'))
  history.messages.value.push(reply('回复二'))
  history.sync()
  const second = history.currentId.value!
  assert.equal(history.entries.value.length, 2)

  // 删除非当前对话：当前对话不受影响。
  history.remove(first)
  assert.deepEqual(history.entries.value.map(e => e.id), [second])
  assert.equal(history.messages.value.length, 2)
  assert.equal(history.currentId.value, second)

  // 删除当前对话：回到新对话，当前消息清空。
  history.remove(second)
  assert.equal(history.entries.value.length, 0)
  assert.equal(history.messages.value.length, 0)
  assert.equal(history.currentId.value, null)
  assert.equal(map.has('examtracker.rezeption'), false)

  // 清空历史：当前对话保留显示且已持久化，但不再作为历史条目；刷新也不自动归档。
  history.messages.value.push(user('清空后的当前对话'))
  history.messages.value.push(reply('仍在显示'))
  history.sync()
  assert.equal(history.entries.value.length, 1)
  history.clearAll()
  assert.equal(history.entries.value.length, 0)
  assert.equal(history.messages.value.length, 2)
  assert.equal(history.currentId.value, null)
  assert.ok(map.get('examtracker.rezeption'))
  const afterClear = createConversationHistory(storage, () => now)
  assert.equal(afterClear.entries.value.length, 0)
  assert.equal(afterClear.messages.value.length, 2)
  // 继续提问后，当前对话重新归档为一条新历史。
  now += 100
  afterClear.messages.value.push(user('接着问'))
  afterClear.messages.value.push(reply('接着答'))
  afterClear.sync()
  assert.equal(afterClear.entries.value.length, 1)
  assert.equal(afterClear.entries.value[0]?.title, '清空后的当前对话')
  assert.equal(afterClear.entries.value[0]?.messages.length, 4)
})

test('existing session and history migrate without losing the current conversation', () => {
  const { storage, map } = memoryStorage()
  // 旧版本会话：无 id，加载后自动纳入历史。
  map.set('examtracker.rezeption', JSON.stringify({ version: 1, messages: [user('旧会话提问'), reply('旧回复')] }))
  const migrated = createConversationHistory(storage, () => 9000)
  assert.equal(migrated.entries.value.length, 1)
  assert.equal(migrated.entries.value[0]?.title, '旧会话提问')
  assert.ok(migrated.currentId.value)
  const saved = JSON.parse(map.get('examtracker.rezeption')!)
  assert.equal(saved.version, 2)
  assert.equal(saved.id, migrated.currentId.value)

  // 有会话 id 但历史记录丢失（或被清空）：重新归档，避免当前对话在侧栏消失。
  saveSession(storage, [user('当前对话'), reply('回复')], 'conv-orphan')
  saveHistory(storage, [])
  const repaired = createConversationHistory(storage, () => 9500)
  assert.equal(repaired.entries.value.length, 1)
  assert.equal(repaired.currentId.value, 'conv-orphan')
  assert.equal(repaired.entries.value[0]?.id, 'conv-orphan')

  // 损坏的历史与损坏的会话均退回空状态，不抛出。
  map.set(HISTORY_KEY, '{broken')
  map.set('examtracker.rezeption', '{broken')
  const broken = createConversationHistory(storage, () => 9900)
  assert.deepEqual(broken.messages.value, [])
  assert.deepEqual(broken.entries.value, [])
  assert.equal(broken.currentId.value, null)
})

test('recoverMessages tolerates malformed history content', () => {
  const recovered = recoverMessages([
    null, 1, { role: 'other', text: 'x' },
    { role: 'user', text: '问题' },
    { role: 'assistant', text: '' },
    { role: 'assistant', text: '回复', response: { kind: 'CHAT', message: '回复', context: null } },
    { role: 'user', text: '又一句' },
  ])
  assert.equal(recovered.length, 5)
  assert.equal(recovered[0]?.text, '问题')
  assert.equal(recovered[1]?.failed?.code, 'INTERRUPTED')
  assert.equal(recovered[1]?.failed?.retryText, '问题')
  assert.equal(recovered[2]?.text, '回复')
  assert.equal(recovered[4]?.failed?.code, 'INTERRUPTED')
  assert.equal(recovered[4]?.failed?.retryText, '又一句')
})

test('generated conversation ids are non-empty and distinct', () => {
  const ids = new Set(Array.from({ length: 20 }, () => createConversationId()))
  assert.equal(ids.size, 20)
  for (const id of ids) assert.ok(id.length >= 8)
})
