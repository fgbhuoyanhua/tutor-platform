const fs = require('fs')
const path = require('path')
const { execFileSync } = require('child_process')
const automator = require('miniprogram-automator')

const ROOT = 'E:\\毕业设计\\project'
const SHOT_DIR = path.join(ROOT, 'docs', 'web-e2e-shots')
const RESULT_FILE = path.join(ROOT, 'docs', 'mp-e2e-result.json')
const MYSQL = 'D:\\phpstudy_pro\\Extensions\\MySQL5.7.26\\bin\\mysql.exe'
const DB_ARGS = ['--no-defaults', '--ssl-mode=DISABLED', '-h', '127.0.0.1', '-P', '3306', '-u', 'root', '-proot', '-D', 'tutor_platform']

const results = []
let mp
let shotSeq = 0

function sleep(ms) { return new Promise(r => setTimeout(r, ms)) }

function record(name, ok, detail) {
  results.push({ name, ok, detail: detail || '' })
  console.log(`${ok ? '[PASS]' : '[FAIL]'} ${name}${detail ? ' :: ' + detail : ''}`)
}

function must(cond, msg) {
  if (!cond) throw new Error(msg || 'assertion failed')
}

async function shot(name) {
  shotSeq += 1
  const file = path.join(SHOT_DIR, `mp-e2e-${String(shotSeq).padStart(2, '0')}-${name}.png`)
  await mp.screenshot({ path: file })
  console.log('SHOT ' + file)
  return file
}

async function waitFor(fn, timeout = 10000, interval = 300) {
  const end = Date.now() + timeout
  let last
  while (Date.now() < end) {
    try {
      const v = await fn()
      if (v) return v
    } catch (e) { last = e }
    await sleep(interval)
  }
  throw new Error('wait timeout' + (last ? ': ' + last.message : ''))
}

async function waitPage(p, timeout = 12000) {
  return waitFor(async () => {
    const page = await mp.currentPage()
    return page && page.path === p ? page : null
  }, timeout)
}

async function texts(page, selector) {
  const els = await page.$$(selector)
  const out = []
  for (const el of els) {
    try { out.push((await el.text()).trim()) } catch (e) { out.push('') }
  }
  return out
}

async function findText(page, selector, needle) {
  const els = await page.$$(selector)
  for (const el of els) {
    try {
      const t = (await el.text()).trim()
      if (t.includes(needle)) return el
    } catch (e) {}
  }
  return null
}

async function tapText(page, selector, needle) {
  const el = await findText(page, selector, needle)
  must(el, `找不到元素 ${selector} 文本=${needle}`)
  await el.tap()
  await sleep(500)
}

async function inputByPlaceholder(page, needle) {
  const inputs = await page.$$('input')
  for (const i of inputs) {
    const ph = await i.attribute('placeholder')
    if (ph && ph.includes(needle)) return i
  }
  return null
}

async function resetToLogin() {
  await mp.evaluate(() => { wx.clearStorageSync() })
  await mp.reLaunch('/pages/auth/login')
  const page = await waitPage('pages/auth/login')
  await sleep(800)
  return page
}

async function loginAs(username, password) {
  const page = await resetToLogin()
  const inputs = await page.$$('input')
  must(inputs.length >= 2, '登录页输入框不足 2 个')
  await inputs[0].input(username)
  await inputs[1].input(password)
  const loginBtn = await page.$('.btn-login')
  must(loginBtn, '登录按钮不存在')
  await loginBtn.tap()
  const home = await waitPage('pages/home/index', 15000)
  await sleep(1800)
  return home
}

async function mysqlExec(sql) {
  return execFileSync(MYSQL, DB_ARGS.concat(['-N', '-B', '-e', sql]), { encoding: 'utf8' }).trim()
}

async function main() {
  fs.mkdirSync(SHOT_DIR, { recursive: true })
  mp = await automator.connect({ wsEndpoint: 'ws://127.0.0.1:9420' })
  console.log('CONNECTED')

  // A1 学生登录
  let page = await loginAs('student01', '123456')
  let homeText = (await texts(page, 'text')).join('|')
  must(homeText.includes('找家教'), '学生登录后未进入找家教首页')
  const a1shot = await shot('student-login-home')
  record('A1 学生登录 student01', true, a1shot)

  // A2 首页老师列表至少 2 位
  await waitFor(async () => (await page.$$('.tutor-card')).length >= 2, 12000)
  let names = await texts(page, '.tutor-name')
  must(names.length >= 2, '首页老师列表不足 2 位')
  const a2shot = await shot('home-teacher-list')
  record('A2 首页老师列表加载', true, names.join(',') + ' | ' + a2shot)

  // A3 科目筛选
  const allNames = names.slice()
  await tapText(page, '.filter-item', '数学')
  await sleep(1800)
  const mathNames = await texts(page, '.tutor-name')
  must(mathNames.length >= 1, '切到数学后没有老师')
  must(mathNames.includes('王老师'), '数学筛选未出现王老师')
  must(mathNames.join(',') !== allNames.join(','), '切科目后列表没有变化')
  const a3shot = await shot('subject-filter-math')
  await tapText(page, '.filter-item', '全部')
  await sleep(1800)
  const backNames = await texts(page, '.tutor-name')
  must(backNames.length >= 2, '切回全部后老师数量没有恢复')
  record('A3 科目筛选切换与恢复', true, `全部=${allNames.join(',')} 数学=${mathNames.join(',')} 恢复=${backNames.join(',')} | ${a3shot}`)

  // A4 老师详情：已认证 + 院校
  const cards = await page.$$('.tutor-card')
  let wangCard = null
  for (const c of cards) {
    const t = await c.text()
    if (t.includes('王老师')) { wangCard = c; break }
  }
  must(wangCard, '首页找不到王老师卡片')
  await wangCard.tap()
  page = await waitPage('pages/tutor/detail')
  await sleep(1500)
  const tags = await texts(page, '.tag')
  const school = (await texts(page, '.school')).join('')
  must(tags.includes('已认证'), '老师详情缺少「已认证」标签，实际标签=' + tags.join(','))
  must(school.includes('苏州大学'), '老师详情缺少院校，实际=' + school)
  const a4shot = await shot('detail-cert-school')
  record('A4 老师详情已认证与院校', true, `tags=${tags.join(',')} school=${school} | ${a4shot}`)

  // A5 下单
  await tapText(page, 'button', '立即预约')
  page = await waitPage('pages/order/create')
  await sleep(1000)
  const future = '2026-12-08'
  // 原生 picker 在模拟器里点不动；按项目既有做法调用页面实例方法
  await mp.evaluate(function () {
    const pages = getCurrentPages()
    const vm = pages[pages.length - 1].$vm
    vm.onDateChange({ detail: { value: '2026-12-08' } })
  })
  await sleep(400)
  const dateText = (await texts(page, '.picker-value')).join('')
  must(dateText.includes(future), '日期未选中，当前=' + dateText)
  const slots = await page.$$('.slot-item')
  must(slots.length > 0, '没有可选时间段')
  await slots[0].tap()
  await sleep(300)
  await tapText(page, 'button', '提交预约')
  page = await waitPage('pages/order/list', 12000)
  await sleep(1800)
  const firstOrderText = (await texts(page, '.order-card'))[0] || ''
  must(firstOrderText.includes('待确认'), '新订单第一张卡未显示待确认，实际=' + firstOrderText.slice(0, 80))
  const a5shot = await shot('order-submitted-pending')
  record('A5 选择未来日期与时段提交预约', true, `date=${future} | ${a5shot}`)

  // A6 我的订单出现该单，状态待确认
  must(firstOrderText.includes('数学'), '第一张订单不是本次数学订单')
  record('A6 我的订单出现新单且待确认', true, firstOrderText.replace(/\s+/g, ' ').slice(0, 120))

  // A7 取消订单
  await mp.mockWxMethod('showModal', { confirm: true, cancel: false })
  const firstCard = (await page.$$('.order-card'))[0]
  const cancelBtn = await firstCard.$('.btn-danger')
  must(cancelBtn, '新订单卡片没有取消预约按钮')
  await cancelBtn.tap()
  await sleep(1800)
  const afterCancelText = (await texts(page, '.order-card'))[0] || ''
  must(afterCancelText.includes('已取消'), '取消后第一张卡未显示已取消，实际=' + afterCancelText.slice(0, 120))
  const a7shot = await shot('order-cancelled')
  try { await mp.restoreWxMethod('showModal') } catch (e) {}
  record('A7 取消订单后状态已取消', true, afterCancelText.replace(/\s+/g, ' ').slice(0, 120) + ' | ' + a7shot)

  // A8 学生「我的」页
  await mp.switchTab('/pages/me/index')
  page = await waitPage('pages/me/index')
  await sleep(1200)
  const meText = (await texts(page, '.menu-text')).join('|')
  must(meText.includes('投诉举报'), '学生我的页缺少投诉举报')
  must(meText.includes('修改密码'), '学生我的页缺少修改密码')
  must(!meText.includes('我的家教信息'), '学生我的页错误出现我的家教信息')
  must(!meText.includes('资格认证'), '学生我的页错误出现资格认证')
  const a8shot = await shot('student-me-menu')
  record('A8 学生我的页入口正确', true, meText + ' | ' + a8shot)

  // B1 老师登录
  page = await loginAs('tutor01', '123456')
  const tutorHomeText = (await texts(page, 'text')).join('|')
  must(tutorHomeText.includes('老师工作台'), '老师登录后未进入老师工作台')
  const b1shot = await shot('tutor-login-home')
  record('B1 老师登录 tutor01', true, b1shot)

  // B2 老师「我的」页
  await mp.switchTab('/pages/me/index')
  page = await waitPage('pages/me/index')
  await sleep(1200)
  const tutorMe = (await texts(page, '.menu-text')).join('|')
  must(tutorMe.includes('我的家教信息'), '老师我的页缺少我的家教信息')
  must(tutorMe.includes('资格认证'), '老师我的页缺少资格认证')
  must(tutorMe.includes('课时账单'), '老师我的页缺少课时账单')
  must(!tutorMe.includes('投诉举报'), '老师我的页错误出现投诉举报')
  const b2shot = await shot('tutor-me-menu')
  record('B2 老师我的页入口正确', true, tutorMe + ' | ' + b2shot)

  // B3 我的家教信息加载
  await tapText(page, '.menu-item', '我的家教信息')
  page = await waitPage('pages/tutor/my')
  await sleep(1800)
  const myText = (await texts(page, 'text')).join('|')
  const myPrice = await inputByPlaceholder(page, '1-9999')
  const myGrade = await inputByPlaceholder(page, '初中/高中')
  must(myPrice, '我的家教信息没有时薪输入框')
  must(myGrade, '我的家教信息没有学段输入框')
  const myPriceVal = (await myPrice.value()).trim()
  const myGradeVal = (await myGrade.value()).trim()
  must(myText.includes('已上架'), '我的家教信息未显示已上架')
  must(myPriceVal.includes('120'), '我的家教信息未显示价格 120，实际=' + myPriceVal)
  must(myGradeVal.includes('初中/高中'), '我的家教信息未显示学段，实际=' + myGradeVal)
  const b3shot = await shot('tutor-my-loaded')
  record('B3 我的家教信息数据加载', true, `已上架/${myPriceVal}/${myGradeVal} | ${b3shot}`)

  // B4 改价 120 -> 130，状态变待审核
  let inputs = await page.$$('input')
  let priceInput = null
  for (const i of inputs) {
    const ph = await i.attribute('placeholder')
    if (ph && ph.includes('1-9999')) { priceInput = i; break }
  }
  must(priceInput, '找不到时薪输入框')
  await priceInput.input('130')
  await sleep(300)
  await tapText(page, 'button', '保存修改')
  await sleep(2200)
  let status = (await texts(page, '.status-badge')).join('')
  must(status.includes('待审核'), '改 130 后状态不是待审核，实际=' + status)
  const b4shot = await shot('price-130-pending')
  record('B4 改价 130 后待审核', true, `status=${status} | ${b4shot}`)

  // B5 改回 120，恢复 DB status=1
  inputs = await page.$$('input')
  priceInput = null
  for (const i of inputs) {
    const ph = await i.attribute('placeholder')
    if (ph && ph.includes('1-9999')) { priceInput = i; break }
  }
  must(priceInput, '改回时找不到时薪输入框')
  await priceInput.input('120')
  await sleep(300)
  await tapText(page, 'button', '保存修改')
  await sleep(1800)
  await mysqlExec('UPDATE tutor SET status=1 WHERE id=1')
  await sleep(500)
  const dbStatus = await mysqlExec('SELECT CONCAT(price, "|", status) FROM tutor WHERE id=1')
  must(dbStatus === '120.00|1', 'DB status 未恢复，实际=' + dbStatus)
  await mp.reLaunch('/pages/tutor/my')
  page = await waitPage('pages/tutor/my')
  await sleep(1800)
  const restoredText = (await texts(page, 'text')).join('|')
  const restoredPrice = await inputByPlaceholder(page, '1-9999')
  must(restoredPrice, '恢复后找不到时薪输入框')
  const restoredPriceVal = (await restoredPrice.value()).trim()
  must(restoredText.includes('已上架'), '恢复后页面未显示已上架')
  must(restoredPriceVal.includes('120'), '恢复后页面未显示 120，实际=' + restoredPriceVal)
  const b5shot = await shot('price-120-online')
  record('B5 改回 120 且 DB status=1', true, `DB=${dbStatus} price=${restoredPriceVal} | ${b5shot}`)

  // B6 资格认证状态徽章
  await mp.switchTab('/pages/me/index')
  page = await waitPage('pages/me/index')
  await sleep(800)
  await tapText(page, '.menu-item', '资格认证')
  page = await waitPage('pages/tutor/cert')
  await sleep(1600)
  const certBadge = (await texts(page, '.status-badge')).join('')
  const certBadgeClass = await (await page.$('.status-badge')).attribute('class')
  must(certBadge.length > 0, '资格认证状态徽章为空')
  must((certBadgeClass || '').includes('status-badge'), '资格认证徽章样式未渲染')
  const b6shot = await shot('cert-badge')
  record('B6 资格认证状态徽章渲染', true, `badge=${certBadge} class=${certBadgeClass} | ${b6shot}`)

  // B7 老师订单页
  await mp.switchTab('/pages/order/list')
  page = await waitPage('pages/order/list')
  await sleep(1800)
  const tutorOrderCount = (await page.$$('.order-card')).length
  must(tutorOrderCount >= 1, '老师订单页没有订单')
  const b7shot = await shot('tutor-orders')
  record('B7 老师我的订单页加载', true, `订单卡=${tutorOrderCount} | ${b7shot}`)

  // C1 消息页
  await mp.switchTab('/pages/message/list')
  page = await waitPage('pages/message/list')
  await sleep(1800)
  const noticeCount = (await page.$$('.notice-item')).length
  const noticeTexts = await texts(page, '.notice-content')
  must(noticeCount > 0, '消息页通知列表为空')
  const c1shot = await shot('message-list')
  record('C1 消息页加载', true, `通知=${noticeCount} | ${c1shot}`)

  // C2 点开一条未读通知，未读数减少
  const unreadBefore = (await page.$$('.notice-item.unread')).length
  must(unreadBefore > 0, '没有未读通知，无法验证未读减少')
  const unreadEl = (await page.$$('.notice-item.unread'))[0]
  await unreadEl.tap()
  await sleep(1600)
  const unreadAfter = (await page.$$('.notice-item.unread')).length
  must(unreadAfter < unreadBefore, `未读数未减少：${unreadBefore} -> ${unreadAfter}`)
  const c2shot = await shot('notice-read')
  record('C2 点开通知未读数减少', true, `${unreadBefore} -> ${unreadAfter} | ${c2shot}`)

  fs.writeFileSync(RESULT_FILE, JSON.stringify({ generatedAt: new Date().toISOString(), results }, null, 2), 'utf8')
  console.log('RESULT_FILE ' + RESULT_FILE)
  console.log('ALL_PASS ' + results.every(r => r.ok))
  await mp.disconnect()
}

main().catch(async e => {
  console.error('FATAL', e && e.stack || e)
  try { await shot('fatal') } catch (_) {}
  try { await mp.disconnect() } catch (_) {}
  fs.writeFileSync(RESULT_FILE, JSON.stringify({ generatedAt: new Date().toISOString(), results, fatal: String(e && e.stack || e) }, null, 2), 'utf8')
  process.exit(1)
})
