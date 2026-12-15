import ops from './operations-zh'
import src from './sources-zh'
import admin from './admin-zh'
import type en from './en'

export default {
  admin, src, ops,
  title: '考试日程',
  intro: '按日期和地点查找语言考试，了解各场次的报名开始时间。',
  language: '语言', theme: '主题', system: '跟随系统', light: '浅色', dark: '深色',
  help: '使用说明', close: '关闭',
  guidance: [
    '选择考试语言、品牌或国家来缩小范围。考试日期和报名开始日期可单独筛选，也可组合使用。',
    '日期和时间按考试机构公布的当地时间显示。报名已经开始不代表仍有考位。',
    'ExamTracker 是独立的信息查询平台。请前往官方来源核实日程变化和报名要求。',
  ],
  filters: '筛选条件', reset: '重置', apply: '应用筛选',
  languageIds: '考试语言', brandIds: '考试品牌', countryIds: '国家或地区',
  typeIds: '考试名称', levelIds: '考试等级', cityIds: '考试城市', centerIds: '考试中心', statuses: '场次状态',
  any: '不限', search: '搜索选项', clear: '清除', noOptions: '暂无可选项',
  pendingCounts: '应用筛选后将更新各选项的场次数。', remove: '移除{name}',
  pageSize: '每页条数', firstPage: '返回第一页', pageEmpty: '当前页暂无场次',
  cityUnknown: '具体考试城市暂未公布',
  examDate: '考试日期', registrationDate: '报名开始日期',
  from: '开始日期', to: '结束日期', reversed: '结束日期不能早于开始日期。',
  scope: { CURRENT: '近期场次', HISTORY: '历史场次', ALL: '全部' },
  sortLabel: '排序方式',
  sort: {
    EXAM_ASC: '考试日期从早到晚', EXAM_DESC: '考试日期从晚到早',
    REGISTRATION_ASC: '报名时间从早到晚', REGISTRATION_DESC: '报名时间从晚到早',
    UPDATED_DESC: '最近更新优先',
  },
  status: { SCHEDULED: '正常', RESCHEDULED: '改期', CANCELLED: '取消', POSTPONED: '延期' },
  loading: '正在加载考试日程…', empty: '暂无考试场次', emptyHint: '考试日程发布后，场次信息会显示在这里。',
  noMatch: '没有符合条件的场次', change: '请调整日期范围或重置筛选条件。',
  error: '暂时无法获取考试日程', errorHint: '未能加载场次信息，请稍后重试。',
  directoryError: '部分筛选选项加载失败。',
  retry: '重新加载', unknown: '暂未公布', source: '官方来源',
  previous: '上一页', next: '下一页', stale: '信息可能已过期',
  pagination: '场次分页', pageNumber: '第 {n} 页',
  earliest: '最早报名日期', originalDate: '原考试日期', datePending: '新日期待定',
  batchCount: '{count} 个批次', details: '查看详情', collapse: '收起详情', windows: '报名批次',
  registrationNote: '请向考试机构核对各批次的报名资格。报名开始不代表仍有考位。',
  historicalNote: '以下报名信息仅供查阅。', noWindows: '暂未公布报名批次。',
  matched: '日期命中', inherited: '沿用上级安排',
  addressUnknown: '报名地址暂未公布', zoneUnknown: '时区未注明',
  registrationSite: '官方报名入口', unavailableLink: '链接不可用',
  opening: {
    FIXED_DATE: '日期未知', NOT_ANNOUNCED: '暂未公布', ROLLING: '滚动报名',
    ALREADY_OPEN: '核验时已开放', CONTACT_CENTER: '请联系考试中心', UNKNOWN: '开放时间未知',
  },
  method: {
    ONLINE: '在线报名', EMAIL: '邮件报名', PHONE: '电话报名', IN_PERSON: '现场报名',
    POSTAL: '邮寄报名', OTHER: '其他报名方式', UNKNOWN: '报名方式未知',
  },
  fresh: '已核验', partlyStale: '部分来源可能已过期', pending: '待核验',
  archived: '已归档', noSources: '暂无来源信息', verified: '最近核验',
  notice: '实际考试安排及报名要求以考试机构公布的信息为准。',
} satisfies typeof en
