import test from 'node:test'
import assert from 'node:assert/strict'
import { cases, type AcceptanceCase, type Expectation } from '../acceptance/cases.ts'
import {
  buildExpectedQuery, compareQuery, judgeTurn, normalizeQuery, percentile95, resolveRange,
  summarize, todayInZone, validateCaseDefinitions,
  type CaseOutcome, type JudgeContext, type ObservedTurn, type QueryDirectory, type TurnSummary,
} from '../acceptance/judge.ts'

const directory: QueryDirectory = {
  type: name => name === 'Goethe-Zertifikat' ? '3' : undefined,
  level: name => ({ A1: '1', A2: '2', B1: '3', B2: '4', C1: '5', C2: '6' } as Record<string, string>)[name],
  country: code => ({ DE: '57', AT: '12', CH: '43', FR: '75', GB: '77', CA: '38' } as Record<string, string>)[code],
  city: (name, country) => {
    const ids: Record<string, string> = {
      'Berlin:DE': '1001', 'Munich:DE': '1002', 'London:GB': '1005', 'London:CA': '1006',
    }
    return ids[country ? `${name}:${country}` : name]
  },
  center: name => ({
    'Goethe-Institut Berlin': '2001', 'Goethe-Institut München': '2002', 'Goethe-Institut Zürich': '2004',
  } as Record<string, string>)[name],
  centerCity: name => name === 'Goethe-Institut Berlin' ? { name: 'Berlin', country: 'DE' } : undefined,
}
const context: JudgeContext = { today: '2026-12-25', directory }
const ok = (body: unknown): ObservedTurn => ({ status: 200, body })

test('用例定义满足固定 40 条、9 条必问与 13 条日期覆盖', () => {
  assert.deepEqual(validateCaseDefinitions(), [])
  assert.equal(cases.length, 40)
  assert.equal(cases.filter(item => item.locale === 'zh-CN').length, 20)
  assert.equal(cases.filter(item => item.locale === 'en').length, 20)
  assert.equal(cases.filter(item => item.tags?.includes('required')).length, 9)
  assert.equal(cases.filter(item => item.tags?.includes('date')).length, 13)
  const ids = new Set(cases.map(item => item.id))
  assert.equal(ids.size, 40)
  for (const category of ['direct', 'country', 'relative-date', 'follow-up', 'place', 'clarify', 'date-kind',
    'date-range', 'centers', 'empty', 'out-of-scope', 'chat', 'reset', 'scope-boundary']) {
    assert.ok(cases.some(item => item.categories.includes(category as never)), `缺少分类 ${category}`)
  }
})

test('相对日期按请求时区与后端规则解析', () => {
  // 2026-12-25 是周五：下周为 12-28 至 01-03；下个月为完整 1 月。
  assert.deepEqual(resolveRange('NEXT_WEEK', '2026-12-25'), { from: '2026-12-28', to: '2027-01-03' })
  assert.deepEqual(resolveRange('NEXT_MONTH', '2026-12-25'), { from: '2027-01-01', to: '2027-01-31' })
  assert.deepEqual(resolveRange('TODAY', '2026-12-25'), { from: '2026-12-25', to: '2026-12-25' })
  assert.deepEqual(resolveRange({ from: '2020-01-01', to: '2020-01-31' }, '2026-12-25'), { from: '2020-01-01', to: '2020-01-31' })
  // 周一时“下周”是 7 天后的周一，而不是当天。
  assert.deepEqual(resolveRange('NEXT_WEEK', '2026-12-21'), { from: '2026-12-28', to: '2027-01-03' })
  assert.deepEqual(resolveRange('NEXT_WEEK', '2026-12-27'), { from: '2026-12-28', to: '2027-01-03' })
  assert.deepEqual(resolveRange('NEXT_MONTH', '2026-12-31'), { from: '2027-01-01', to: '2027-01-31' })
  assert.deepEqual(resolveRange('NEXT_MONTH', '2027-01-15'), { from: '2027-02-01', to: '2027-02-28' })
  assert.equal(todayInZone(new Date('2026-12-25T16:30:00Z'), 'Asia/Shanghai'), '2026-12-26')
  assert.equal(todayInZone(new Date('2026-12-25T15:30:00Z'), 'Asia/Shanghai'), '2026-12-25')
  assert.throws(() => resolveRange('NEXT_MONTH', '2026-13-01'))
})

test('查询期望按公开目录 ID 规范化，并核对所有维度与分页默认值', () => {
  const built = buildExpectedQuery({
    type: 'Goethe-Zertifikat', level: 'B1', country: 'DE', city: { name: 'Berlin' },
    examDates: 'NEXT_MONTH',
  }, context)
  assert.deepEqual(built.violations, [])
  assert.deepEqual(built.query.typeIds, ['3'])
  assert.deepEqual(built.query.levelIds, ['3'])
  assert.deepEqual(built.query.countryIds, ['57'])
  assert.deepEqual(built.query.cityIds, ['1001'])
  assert.equal(built.query.examFrom, '2027-01-01')
  assert.equal(built.query.examTo, '2027-01-31')
  assert.equal(built.query.scope, 'CURRENT')
  assert.equal(built.query.sort, 'EXAM_ASC')
  assert.equal(built.query.page, 1)
  assert.equal(built.query.size, 10)

  const missing = buildExpectedQuery({ type: 'Unknown' }, context)
  assert.match(missing.violations[0] ?? '', /缺少考试类型 Unknown/)

  const raw = { typeIds: [3], levelIds: [3], countryIds: [57], cityIds: [1001],
    examFrom: '2027-01-01', examTo: '2027-01-31', scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 }
  const normalized = normalizeQuery(raw)
  assert.deepEqual(normalized.violations, [])
  assert.deepEqual(compareQuery(built.query, normalized.query!, 'query'), [])

  const wrongDefaults = normalizeQuery({ ...raw, page: 2, size: 20, scope: 'HISTORY' })
  const diffs = compareQuery(built.query, wrongDefaults.query!, 'query')
  assert.equal(diffs.length, 3)
  assert.ok(diffs.some(item => item.includes('examFrom') === false && item.includes('page')))
  assert.match(normalizeQuery({ typeIds: '3' }).violations.join('；'), /应为数组/)
})

test('EXAMS 核对总数、items 数与 5+5 分页设置', () => {
  const expect: Expectation = { kind: 'EXAMS', total: 12, query: { type: 'Goethe-Zertifikat', level: 'B1', country: 'DE' } }
  const base = {
    kind: 'EXAMS', message: '符合条件的场次如下。',
    query: { typeIds: [3], levelIds: [3], countryIds: [57], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
    context: { query: { typeIds: [3], levelIds: [3], countryIds: [57], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
      goal: 'EXAMS', pending: null, unresolved: null, missingPlace: null },
    total: 12, page: 1, size: 10, items: Array.from({ length: 10 }, (_, i) => ({ exam: { id: i + 1 } })),
  }
  assert.deepEqual(judgeTurn(expect, ok(base), context), [])
  // page 2（加载更多）不属于对话首轮返回。
  const page2 = { ...base, page: 2, items: [{ exam: { id: 11 } }, { exam: { id: 12 } }], total: 12 }
  assert.ok(judgeTurn(expect, ok(page2), context).some(item => item.includes('page')))
  // 缺卡片。
  const short = { ...base, items: base.items.slice(0, 9) }
  assert.ok(judgeTurn(expect, ok(short), context).some(item => item.includes('items 数量')))
  // 返回 0 条应是 CENTERS/EMPTY 而非 EXAMS。
  const zero = { ...base, total: 0, items: [] }
  assert.ok(judgeTurn(expect, ok(zero), context).some(item => item.includes('total 不应为 0')))
  // context.query 与 query 漂移。
  const drift = { ...base, context: { ...base.context, query: { ...base.context.query, levelIds: [4] } } }
  assert.ok(judgeTurn(expect, ok(drift), context).some(item => item.includes('context.query 与响应 query 不一致')))
})

test('CLARIFY 核对字段、选项、pending 与保留条件', () => {
  const zh = cases.find(item => item.id === 'zh-02')!
  const expect = zh.steps[0]!.expect
  const body = {
    kind: 'CLARIFY', message: '请选择考试等级。', field: 'LEVEL',
    options: ['A1', 'A2', 'B1', 'B2', 'C1', 'C2'].map((name, i) => ({ id: i + 1, name })),
    context: { query: { typeIds: [3], countryIds: [57], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
      goal: 'EXAMS', pending: 'LEVEL', unresolved: null, missingPlace: null },
  }
  assert.deepEqual(judgeTurn(expect, ok(body), context), [])

  // 城市消歧按前缀匹配，编号来自 seed.sql。
  const cityCase = cases.find(item => item.id === 'zh-14')!
  const cityExpect = cityCase.steps[0]!.expect
  const cityBody = {
    kind: 'CLARIFY', message: '请选择具体地点。', field: 'CITY',
    options: [{ id: 1005, name: '伦敦 · 英国 #1005' }, { id: 1006, name: '伦敦 · 加拿大 #1006' }],
    context: { query: { typeIds: [3], levelIds: [3], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
      goal: 'EXAMS', pending: 'CITY', unresolved: null, missingPlace: 'CITY' },
  }
  assert.deepEqual(judgeTurn(cityExpect, ok(cityBody), context), [])
  const wrongOrder = { ...cityBody, options: [...cityBody.options].reverse() }
  assert.ok(judgeTurn(cityExpect, ok(wrongOrder), context).some(item => item.includes('开头')))
  const single = { ...cityBody, options: [cityBody.options[0]] }
  assert.ok(judgeTurn(cityExpect, ok(single), context).some(item => item.includes('数量期望 2')))

  // 必问地点：选项为空、保留 type/level。
  const place = cases.find(item => item.id === 'zh-05')!.steps[0]!.expect
  assert.deepEqual(judgeTurn(place, ok({
    kind: 'CLARIFY', message: '请提供国家或城市，或尝试其他拼写。', field: 'PLACE', options: [],
    context: { query: { typeIds: [3], levelIds: [3], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
      goal: 'EXAMS', pending: 'PLACE', unresolved: null, missingPlace: 'PLACE' },
  }), context), [])

  // 点击后上下文 pending 清空，且 context.query 已含新选择。
  const next = cases.find(item => item.id === 'zh-06')!.steps[2]!.expect
  assert.ok(judgeTurn(next, ok({ kind: 'CLARIFY', message: 'x', field: 'LEVEL', options: [] }), context).length > 0)
})

test('CENTERS 核对考点顺序、状态、证据类型和官网链接', () => {
  const centers = cases.find(item => item.id === 'zh-15')!.steps[0]!.expect
  const query = { typeIds: [3], levelIds: [3], countryIds: [57], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 }
  const body = {
    kind: 'CENTERS', message: '已确认以下考点。', query,
    context: { query, goal: 'CENTERS', pending: null, unresolved: null, missingPlace: null },
    items: [
      { centerId: 2001, name: 'Goethe-Institut Berlin', cityId: 1001, cityName: '柏林', countryId: 57, countryName: '德国',
        officialUrl: 'https://example.org/goethe-berlin', sessionAvailability: 'HAS_MATCHING_SESSIONS',
        evidence: { sessionId: 3001, sourceUrl: null, verifiedAt: null } },
      { centerId: 2002, name: 'Goethe-Institut München', cityId: 1002, cityName: '慕尼黑', countryId: 57, countryName: '德国',
        officialUrl: 'https://example.org/goethe-munich', sessionAvailability: 'HAS_MATCHING_SESSIONS',
        evidence: { sessionId: 3009, sourceUrl: null, verifiedAt: null } },
    ],
  }
  assert.deepEqual(judgeTurn(centers, ok(body), context), [])

  // 无当前场次必须来自已核验关联证据。
  const ch = cases.find(item => item.id === 'zh-16')!.steps[0]!.expect
  const chQuery = { typeIds: [3], levelIds: [3], countryIds: [43], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 }
  const chBody = {
    kind: 'CENTERS', message: '已确认以下考点。', query: chQuery,
    context: { query: chQuery, goal: 'CENTERS', pending: null, unresolved: null, missingPlace: null },
    items: [{
      centerId: 2004, name: 'Goethe-Institut Zürich', cityId: 1004, cityName: '苏黎世', countryId: 43, countryName: '瑞士',
      officialUrl: 'https://example.org/goethe-zurich', sessionAvailability: 'NO_CURRENT_SESSIONS',
      evidence: { sessionId: null, sourceUrl: 'https://example.org/zurich-association', verifiedAt: '2026-12-20T10:00:00Z' },
    }],
  }
  assert.deepEqual(judgeTurn(ch, ok(chBody), context), [])
  const missingEvidence = { ...chBody, items: [{ ...chBody.items[0], evidence: { sessionId: null, sourceUrl: null, verifiedAt: null } }] }
  assert.ok(judgeTurn(ch, ok(missingEvidence), context).some(item => item.includes('sourceUrl')))

  // 日期范围无场次：状态 NO_SESSIONS_IN_RANGE，证据为其他当前场次。
  const rangeCase = cases.find(item => item.id === 'zh-04')!.steps[0]!.expect
  const rq = { typeIds: [3], levelIds: [3], countryIds: [57], cityIds: [1001],
    examFrom: '2020-01-01', examTo: '2020-01-31', scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 }
  const rangeBody = {
    kind: 'CENTERS', message: '没有匹配场次，以下考点有可核验依据。', query: rq,
    context: { query: rq, goal: 'EXAMS', pending: null, unresolved: null, missingPlace: null },
    items: [{
      centerId: 2001, name: 'Goethe-Institut Berlin', cityId: 1001, cityName: '柏林', countryId: 57, countryName: '德国',
      officialUrl: 'https://example.org/goethe-berlin', sessionAvailability: 'NO_SESSIONS_IN_RANGE',
      evidence: { sessionId: 3001, sourceUrl: null, verifiedAt: null },
    }],
  }
  assert.deepEqual(judgeTurn(rangeCase, ok(rangeBody), context), [])
})

test('EMPTY、OUT_OF_SCOPE、RESET、CHAT 与错误响应', () => {
  const empty = cases.find(item => item.id === 'zh-17')!.steps[0]!.expect
  const query = { typeIds: [3], levelIds: [3], countryIds: [75], examFrom: '2027-01-01', examTo: '2027-01-31',
    scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 }
  assert.deepEqual(judgeTurn(empty, ok({
    kind: 'EMPTY', message: '暂无匹配场次，也未查到可确认的考点。', query,
    context: { query, goal: 'EXAMS', pending: null, unresolved: null, missingPlace: null },
    suggestion: '移除日期限制',
  }), context), [])
  assert.ok(judgeTurn(empty, ok({ kind: 'EMPTY', message: '暂无匹配场次，也未查到可确认的考点。', query,
    context: { query, goal: 'EXAMS' }, suggestion: '移除日期限制', items: [] }), context)
    .some(item => item.includes('不应带 items')))

  const outside = cases.find(item => item.id === 'zh-18')!.steps[1]!.expect
  const outsideBody = {
    kind: 'OUT_OF_SCOPE', message: '此信息不在收录范围内，报名资格和考位请以官方报名渠道为准。',
    context: {
      query: { typeIds: [3], countryIds: [57], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
      goal: 'EXAMS', pending: 'LEVEL', unresolved: null, missingPlace: null,
    },
  }
  assert.deepEqual(judgeTurn(outside, ok(outsideBody), context), [])
  assert.ok(judgeTurn(outside, ok({ ...outsideBody, query: outsideBody.context.query }), context)
    .some(item => item.includes('不应带顶层 query')))
  assert.ok(judgeTurn(outside, ok({ ...outsideBody, context: { ...outsideBody.context, pending: null } }), context)
    .some(item => item.includes('pending')))

  const reset = cases.find(item => item.id === 'zh-20')!.steps[1]!.expect
  assert.deepEqual(judgeTurn(reset, ok({ kind: 'RESET', message: '查询条件已清除。', context: null }), context), [])
  assert.ok(judgeTurn(reset, ok({ kind: 'RESET', message: '查询条件已清除。', context: { pending: null } }), context)
    .some(item => item.includes('context 应为 null')))

  const chat = cases.find(item => item.id === 'en-19')!.steps[0]!.expect
  assert.deepEqual(judgeTurn(chat, ok({
    kind: 'CHAT', message: 'It’s 17:48 (Asia/Shanghai).', context: null,
  }), context), [])
  assert.ok(judgeTurn(chat, ok({ kind: 'CHAT', message: 'Hello', context: null }), context).length > 0)

  // 失败响应必须按错误处理，绝不能算通过。
  const failed: ObservedTurn = { status: 504, body: { code: 'AI_TIMEOUT', requestId: 'r1' }, errorCode: 'AI_TIMEOUT' }
  assert.deepEqual(judgeTurn(empty, failed, context), ['HTTP 504 AI_TIMEOUT'])
  assert.deepEqual(judgeTurn(empty, { status: 200, body: null }, context), ['响应体不是 JSON 对象'])
})

test('兼容 Jackson 省略 null 字段的真实响应', () => {
  // 后端默认可能省略 null 字段：未选维度缺失等价于空数组/null。
  const expect: Expectation = { kind: 'EXAMS', total: 1,
    query: { type: 'Goethe-Zertifikat', level: 'B1', country: 'AT' } }
  const body = {
    kind: 'EXAMS', message: '符合条件的场次如下。',
    query: { typeIds: [3], levelIds: [3], countryIds: [12], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
    context: { query: { typeIds: [3], levelIds: [3], countryIds: [12], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
      goal: 'EXAMS', pending: null, unresolved: null, missingPlace: null },
    total: 1, page: 1, size: 10, items: [{ exam: { id: 3020 } }],
  }
  assert.deepEqual(judgeTurn(expect, ok(body), context), [])
  // 即使 null 字段被显式序列化也应通过。
  assert.deepEqual(judgeTurn(expect, ok({
    ...body,
    query: { ...body.query, languageIds: null, brandIds: null, cityIds: null, centerIds: null, statuses: null,
      examFrom: null, examTo: null, registrationFrom: null, registrationTo: null },
  }), context), [])
})

test('汇总只计预热后已执行轮次，首轮单列，阻塞不计失败', () => {
  const make = (id: string, locale: 'zh-CN' | 'en', tags: string[], status: CaseOutcome['status'],
    turns: TurnSummary[]): CaseOutcome => ({ id, locale, tags, status, turns })
  assert.equal(percentile95([100, 200, 300]), 300)
  assert.equal(percentile95([]), null)
  assert.equal(percentile95([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20]), 19)

  const firstTurn: TurnSummary = { step: 1, outcome: 'passed', ms: 9000, status: 200, firstTurn: true }
  const passedWarm = (count: number): TurnSummary[] => Array.from({ length: count }, (_, i) => ({
    step: i + 2, outcome: 'passed' as const, ms: 1200, status: 200,
  }))
  const outcomes: CaseOutcome[] = [
    make('zh-01', 'zh-CN', ['date'], 'passed', [firstTurn, { step: 2, outcome: 'passed', ms: 1200, status: 200 }]),
    make('zh-02', 'zh-CN', ['required'], 'passed', [{ step: 1, outcome: 'passed', ms: 1500, status: 200 }]),
    make('en-01', 'en', [], 'failed', [{ step: 1, outcome: 'failed', ms: 2500, status: 504 }]),
    make('en-02', 'en', ['required'], 'blocked', [{ step: 1, outcome: 'blocked', ms: 500, status: 503 }]),
    make('en-03', 'en', [], 'blocked', [
      { step: 1, outcome: 'blocked', ms: null, status: null },
      { step: 2, outcome: 'skipped', ms: null, status: null },
    ]),
    make('en-04', 'en', [], 'passed', passedWarm(17)),
  ]
  const summary = summarize(outcomes)
  assert.equal(summary.cases, 6)
  assert.equal(summary.passed, 3)
  assert.equal(summary.failed, 1)
  assert.equal(summary.blocked, 2)
  assert.deepEqual(summary.zh, { passed: 2, total: 2 })
  assert.deepEqual(summary.en, { passed: 1, total: 4 })
  assert.deepEqual(summary.required, { passed: 1, total: 2, failedIds: [], blockedIds: ['en-02'] })
  assert.deepEqual(summary.date, { passed: 1, total: 1, failedIds: [], blockedIds: [] })
  assert.deepEqual(summary.failedIds, ['en-01'])
  assert.deepEqual(summary.blockedIds, ['en-02', 'en-03'])
  // 共 24 个步骤：1 个跳过；执行 23（通过 20、失败 1、阻塞 2）。
  assert.equal(summary.turns.executed, 23)
  assert.equal(summary.turns.passed, 20)
  assert.equal(summary.turns.failed, 1)
  assert.equal(summary.turns.blocked, 2)
  assert.equal(summary.turns.skipped, 1)
  // 首轮 9000ms 不进入预热统计；预热样本 = 18×1200ms + 1500ms + 2500ms（含超时失败轮）。
  assert.equal(summary.firstTurn?.ms, 9000)
  assert.equal(summary.firstTurn?.caseId, 'zh-01')
  assert.equal(summary.warm.samples, 20)
  assert.equal(summary.warm.within3s, 20)
  assert.equal(summary.warm.within3sRatio, 1)
  assert.equal(summary.warm.p95Ms, 1500)
  assert.equal(summary.warm.sufficient, true)
  assert.equal(summary.perfTargetMet, true)
  // 通过数不足 38 且必问有阻塞 → 不达标。
  assert.equal(summary.passTargetMet, false)
  assert.equal(summary.accepted, false)
  assert.ok(summary.unmet.some(item => item.includes('通过用例数')))
  assert.ok(summary.unmet.some(item => item.includes('必问用例')))
})

test('执行中断时不得判定为验收通过', () => {
  const outcomes: CaseOutcome[] = [{
    id: 'en-19', locale: 'en', status: 'passed',
    turns: [{ step: 1, outcome: 'passed', ms: 300, status: 200 }],
  }]
  const summary = summarize(outcomes, 40)
  assert.equal(summary.complete, false)
  assert.equal(summary.accepted, false)
  assert.ok(summary.unmet.some(item => item.includes('执行被中断')))
})

test('性能样本不足时不把少量钟表问答误判为达标', () => {
  const outcomes: CaseOutcome[] = [{
    id: 'en-19', locale: 'en', status: 'passed',
    turns: [{ step: 1, outcome: 'passed', ms: 300, status: 200 }],
  }]
  const summary = summarize(outcomes)
  assert.equal(summary.warm.samples, 1)
  assert.equal(summary.warm.sufficient, false)
  assert.equal(summary.perfTargetMet, false)
  assert.ok(summary.unmet.some(item => item.includes('性能未判定')))
})

test('范围边界用例要求明确的 EXAM 澄清，拒绝范围外结果', () => {
  const expect = cases.find(item => item.id === 'zh-03')!.steps[0]!.expect
  const query = { scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 }
  const base = {
    kind: 'CLARIFY', field: 'EXAM', options: [{ id: 3, name: 'Goethe-Zertifikat' }],
    context: { query, goal: 'EXAMS', pending: 'EXAM', unresolved: null, missingPlace: null },
  }
  // 当前公开目录只有 Goethe：模型无法选中雅思，应只列出可查考试。
  assert.deepEqual(judgeTurn(expect, ok({ ...base, message: '你想查哪项考试？' }), context), [])
  // 范围边界用例不接受 TYPE、范围外选项或场次结果。
  assert.ok(judgeTurn(expect, ok({
    ...base, field: 'TYPE', options: [], message: '请选择具体考试类别。',
    context: { ...base.context, pending: 'TYPE' },
  }), context).some(item => item.includes('范围边界 field')))
  assert.ok(judgeTurn(expect, ok({
    ...base, options: [{ id: 9, name: 'IELTS Academic' }],
  }), context).some(item => item.includes('不应包含范围外考试')))
  assert.ok(judgeTurn(expect, ok({
    ...base, options: [],
  }), context).some(item => item.includes('options 期望')))
  assert.ok(judgeTurn(expect, ok({
    ...base, field: 'LEVEL', message: '请选择考试等级。',
  }), context).some(item => item.includes('范围边界 field')))
  assert.ok(judgeTurn(expect, ok({
    ...base, message: 'Which exam?',
  }), context).some(item => item.includes('message 应包含')))
  // 边界用例不能靠返回场次或空结果通过。
  assert.ok(judgeTurn(expect, ok({
    kind: 'EXAMS', message: '符合条件的场次如下。', query, context: base.context,
    total: 0, page: 1, size: 10, items: [],
  }), context).some(item => item.includes('kind 期望 CLARIFY')))

  const en = cases.find(item => item.id === 'en-03')!.steps[0]!.expect
  assert.deepEqual(judgeTurn(en, ok({ ...base, message: 'Which exam?' }), context), [])
})

test('中文用例点击步骤与选项 expectations 自洽', () => {
  const date = cases.find(item => item.id === 'zh-07')!
  assert.equal(date.steps[0]!.expect.clarify?.options?.[0], '考试日期')
  assert.equal('click' in date.steps[1]! ? date.steps[1]!.click : '', '考试日期')
  assert.equal(date.steps[0]!.expect.clarify?.field, 'DATE')
  const typedCase: AcceptanceCase = date
  assert.equal(typedCase.locale, 'zh-CN')
})
