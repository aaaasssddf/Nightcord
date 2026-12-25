const $ = selector => document.querySelector(selector)
const labels = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已拒绝', SPAM: '垃圾评论', DELETED: '已删除', ALL: '全部' }
let status = 'PENDING'
let page = 1
let scope = {}
let loadId = 0
const limit = 20
const base = new URL('../api/admin/', location.href)

async function api(path, options) {
  const res = await fetch(new URL(path, base), options)
  if (res.status === 204) return null
  const data = await res.json().catch(() => null)
  if (!res.ok) throw new Error(data?.message || '请求失败，HTTP ' + res.status)
  return data
}

function button(label, handler, style = '') {
  const item = document.createElement('button')
  item.textContent = label
  item.className = style
  item.onclick = handler
  return item
}

function feedback(text, error = false) {
  $('#feedback').textContent = text
  $('#feedback').className = error ? 'error' : ''
}

function previewAvatar(byline, comment) {
  // 只提取本站头像编号，游客头像通过与附件相同的后台鉴权预览。
  const key = /^\/api\/avatars\/([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})$/i.exec(comment.avatarUrl)?.[1]
  if (!key) return
  const guest = key === comment.id
  const image = document.createElement('img')
  image.alt = guest ? '游客上传的头像' : '社交账号头像'
  image.loading = 'lazy'
  image.onerror = () => image.remove()
  image.src = new URL(guest ? 'comments/' + key + '/avatar' : '../avatars/' + key, base)
  byline.prepend(image)
}

function render(comment) {
  const row = $('#row').content.cloneNode(true)
  const find = selector => row.querySelector(selector)
  previewAvatar(find('.byline'), comment)
  find('strong').textContent = comment.nickname
  find('.badge').textContent = labels[comment.status] + (comment.pinned ? ' · 置顶' : '')
  find('.badge').dataset.state = comment.status
  find('time').textContent = new Date(comment.createdAt).toLocaleString('zh-CN')
  find('.source').textContent = [comment.siteKey, comment.articleId, comment.parentId ? '回复' : '主评论'].join('  /  ')
  find('.body').textContent = comment.content

  async function change(path, method) {
    const panel = $('#records')
    panel.inert = true
    try {
      await api(path, { method })
      await refresh()
    } catch (error) {
      feedback(error.message, true)
    } finally {
      panel.inert = false
    }
  }

  for (const file of comment.attachments) {
    const type = file.mediaType.split('/')[0]
    const preview = document.createElement(type === 'image' ? 'img' : type === 'audio' ? 'audio' : 'video')
    preview.src = new URL('attachments/' + file.id, base)
    if (type === 'image') {
      preview.loading = 'lazy'
      preview.alt = file.originalName
    } else {
      preview.controls = true
      preview.preload = 'none'
    }
    const item = document.createElement('div')
    item.className = 'file'
    item.append(preview, document.createTextNode(file.originalName), button('删除附件', () => {
      if (confirm('永久删除附件“' + file.originalName + '”？此操作无法撤销。')) change('attachments/' + file.id, 'DELETE')
    }, 'danger'))
    find('.files').append(item)
  }

  const path = 'comments/' + comment.id
  const action = (label, suffix, style) => find('.actions').append(button(label, () => change(path + '/' + suffix, 'PATCH'), style))
  if (comment.status !== 'DELETED') {
    if (comment.status !== 'APPROVED') action('通过', 'approve?expectedVersion=' + comment.version, 'primary')
    if (comment.status === 'APPROVED' && !comment.parentId) action(comment.pinned ? '取消置顶' : '置顶', comment.pinned ? 'unpin' : 'pin')
    if (comment.status !== 'REJECTED') action('拒绝', 'reject')
    if (comment.status !== 'SPAM') action('标记垃圾', 'spam')
    find('.actions').append(button('删除', () => {
      if (confirm('将这条评论移至已删除？下级回复和附件会一起隐藏。')) change(path, 'DELETE')
    }, 'danger'))
  }
  if (['DELETED', 'REJECTED', 'SPAM'].includes(comment.status)) action('恢复到待审核', 'restore')
  return row
}

async function refresh() {
  const current = ++loadId
  const records = $('#records')
  feedback('')
  records.inert = true
  $('#next').disabled = $('#previous').disabled = true
  document.querySelectorAll('nav button').forEach(b => b.setAttribute('aria-pressed', String(status === b.value)))
  try {
    const rows = await api('comments?' + new URLSearchParams({ ...scope, status, page, limit }))
    if (current !== loadId) return
    if (!rows.length && page > 1) {
      page--
      return refresh()
    }
    records.replaceChildren(...rows.map(render))
    if (!rows.length) {
      const empty = document.createElement('p')
      empty.textContent = status === 'PENDING' ? '当前没有待审核的评论' : '没有符合条件的评论'
      records.append(empty)
    }
    $('#number').textContent = '第 ' + page + ' 页 · 本页 ' + rows.length + ' 条'
    $('#previous').disabled = page === 1
    $('#next').disabled = rows.length < limit
  } catch (error) {
    if (current === loadId) {
      records.replaceChildren()
      $('#number').textContent = ''
      feedback(error.message, true)
    }
  } finally {
    if (current === loadId) records.inert = false
  }
}

for (const [key, text] of Object.entries(labels)) {
  const tab = button(text, () => { status = key; page = 1; refresh() })
  tab.value = key
  $('#filters').append(tab)
}
$('#scope').onsubmit = event => {
  event.preventDefault()
  scope = Object.fromEntries([...new FormData(event.target)].filter(([, value]) => value.trim()))
  page = 1
  refresh()
}
$('#scope').onreset = () => { scope = {}; page = 1; refresh() }
$('#previous').onclick = () => { page--; refresh() }
$('#next').onclick = () => { page++; refresh() }
$('#refresh').onclick = refresh

const dialog = $('dialog')
const report = $('#report')
const file = $('#file')
let reviewed
function resetImport() {
  reviewed = null
  $('#commit').disabled = true
  report.textContent = ''
}
$('#openImport').onclick = () => { file.value = ''; resetImport(); dialog.showModal() }
$('#close').onclick = () => dialog.close()
file.onchange = resetImport
async function migrate(dryRun) {
  const input = file.files[0]
  if (!input || input.size > 4194304) {
    report.textContent = '请选择不超过 4 MiB 的 JSON 文件。'
    return
  }
  const previous = reviewed
  resetImport()
  $('#preview').disabled = file.disabled = $('#close').disabled = true
  dialog.oncancel = event => event.preventDefault()
  try {
    const batch = dryRun ? JSON.parse(await input.text(), (key, value) => {
      if (typeof value === 'number' && Math.abs(value) > Number.MAX_SAFE_INTEGER) {
        throw new Error('数字过长，请把超大 ID 用双引号包裹后重试。')
      }
      return value
    }) : previous
    if (!batch || Array.isArray(batch) || typeof batch !== 'object') throw new Error('请提供包含 comments 的 JSON 对象。')
    const result = await api('imports/comments', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...batch, dryRun })
    })
    if (dryRun) {
      reviewed = batch
      report.textContent = '目标站点 ' + batch.siteKey + '，预计导入 ' + result.wouldImport + ' 条，跳过 ' + result.skipped + ' 条。标为已通过的评论将直接公开。'
      $('#commit').disabled = !result.wouldImport
    } else {
      report.textContent = '已导入 ' + result.imported + ' 条，跳过 ' + result.skipped + ' 条。'
      await refresh()
    }
  } catch (error) {
    report.textContent = error.message
  } finally {
    dialog.oncancel = null
    $('#preview').disabled = file.disabled = $('#close').disabled = false
  }
}
$('#preview').onclick = () => migrate(true)
$('#commit').onclick = () => migrate(false)
refresh()
