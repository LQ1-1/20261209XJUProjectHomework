// 在 Frontend 下运行 node tests/check-source.js，或在命令后追加带引号的网址。
// 该诊断脚本会执行网页脚本并检查可见文字。后台采集结果以 Spring Boot 在线测试为准。
import { createInterface } from 'node:readline/promises'
import { stdin, stdout } from 'node:process'
import { chromium } from '@playwright/test'

const start = Date.now()
function log(step, message) {
  console.log(`[+${((Date.now() - start) / 1000).toFixed(1)}s] [${step}] ${message}`)
}

async function readUrl() {
  let input = process.argv[2]
  if (!input) {
    const prompt = createInterface({ input: stdin, output: stdout })
    try {
      input = await prompt.question('请输入公开考试日程网页链接，然后按回车：')
    } finally {
      prompt.close()
    }
  }
  const value = input.trim()
  if (!URL.canParse(value) || !/^https?:\/\//i.test(value)) {
    throw new Error('请输入以 https:// 或 http:// 开头的完整网址。')
  }
  const url = new URL(value)
  if (url.username || url.password) throw new Error('请使用不含账号和密码的公开网址。')
  return url
}

async function check() {
  const url = await readUrl()
  log('1/6', `网址检查通过，目标站点为 ${url.origin}`)
  log('2/6', '启动独立的 Playwright Chrome 会话，不使用个人浏览器资料…')
  const browser = await chromium.launch({ channel: 'chrome', headless: false, chromiumSandbox: true })
  try {
    const page = await browser.newPage({ acceptDownloads: false, serviceWorkers: 'block' })
    page.on('response', response => {
      const request = response.request()
      if (request.isNavigationRequest() && request.frame() === page.mainFrame()) {
        log('主页面', `HTTP ${response.status()} ${response.statusText()} · ${new URL(response.url()).origin}`)
      } else if (['fetch', 'xhr'].includes(request.resourceType()) && response.status() >= 400) {
        log('动态请求失败', `HTTP ${response.status()} · ${new URL(response.url()).origin}`)
      }
    })
    log('3/6', '发送网页请求，等待响应头（最多 30 秒）…')
    const response = await page.goto(url.href, { waitUntil: 'commit', timeout: 30000 })
    if (!response) throw new Error('未收到主页面响应。')
    const cookies = await response.request().headerValue('cookie')
    log('4/6', `响应类型：${response.headers()['content-type'] || '未知'}，本次请求携带 Cookie 数：${cookies ? cookies.split(';').length : 0}`)
    if (!response.ok()) {
      const reasons = {
        401: '网站要求身份认证',
        403: '服务器拒绝访问，无法仅凭 403 判断具体原因',
        404: '未找到页面，请检查网址',
        429: '网站限制了请求频率，请稍后再试',
      }
      throw new Error(`HTTP ${response.status()}，${reasons[response.status()] || '网页请求失败'}。已停止，未执行日期检查。`)
    }
    log('5/6', '等待网页结构加载，再给动态内容 5 秒加载时间…')
    await page.waitForLoadState('domcontentloaded', { timeout: 30000 })
    await page.waitForTimeout(5000)
    log('6/6', `读取页面可见文字，标题：${await page.title() || '（无标题）'}`)
    const text = await page.locator('body').innerText({ timeout: 5000 })
    const dates = [...new Set(text.match(/\b(?:20\d{2}[-/.]\d{1,2}[-/.]\d{1,2}|\d{1,2}[./-]\d{1,2}[./-]20\d{2})\b|20\d{2}年\d{1,2}月\d{1,2}日/g) ?? [])]
    log('结果', `可见文字 ${text.length} 个字符，找到 ${dates.length} 个不同的候选日期。`)
    if (dates.length) console.log('前 10 个候选日期（需核对是否为考试日期）：', dates.slice(0, 10).join('、'))
    else console.log('未匹配到常见数字日期。页面可能需要交互、使用其他日期格式或尚未加载完成。')
  } finally {
    await browser.close()
  }
}

check().catch(error => {
  console.error('[测试失败]', error.message.split('\n')[0])
  process.exitCode = 1
})
