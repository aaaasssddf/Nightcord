// 官方登录插件管理界面和本地资料，Nightcord 负责撤销服务端会话。
(() => {
  const plugins = window.ArtalkPlugins ||= {}

  // 在本地居中裁切，原始文件、文件名和照片元数据不会随评论上传。
  async function guestThumbnail(file) {
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type) || file.size > 5 * 1024 * 1024) {
      throw new Error('请选择不超过 5 MiB 的 JPG、PNG 或 WebP 图片')
    }
    const image = await createImageBitmap(file)
    try {
      const size = Math.min(image.width, image.height)
      const canvas = document.createElement('canvas')
      canvas.width = canvas.height = Math.min(128, size)
      const pen = canvas.getContext('2d')
      pen.imageSmoothingQuality = 'high'
      pen.drawImage(image, (image.width - size) / 2, (image.height - size) / 2, size, size,
        0, 0, canvas.width, canvas.height)
      return canvas.toDataURL('image/png')
    } finally {
      image.close()
    }
  }

  function installGuestAvatar(ctx, pending) {
    const editor = ctx.inject('editor')
    const options = ctx.inject('editorPlugs')?.getOptions?.()
    if (!options?.getApi) return
    const signedIn = () => !!ctx.getUser().getData().token
    const wrap = document.createElement('div')
    wrap.className = 'nightcord-guest-avatar'
    wrap.style.cssText = 'align-items:center;flex:none;margin-right:8px;gap:4px'
    wrap.innerHTML = `
      <input type="file" accept="image/jpeg,image/png,image/webp" aria-label="上传游客头像" style="display:none">
      <button type="button" title="选择头像" aria-label="选择头像"
        style="display:flex;align-items:center;gap:4px;height:34px;padding:0 8px;border:1px dashed var(--at-color-border);border-radius:6px;background:transparent;color:var(--at-color-main);cursor:pointer;font-size:13px">
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true">
          <path d="M4 6.5h3l1.8-3h6.4l1.8 3h3a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-10a2 2 0 0 1 2-2Z"/>
          <circle cx="12" cy="13" r="4"/>
        </svg>头像
      </button>
      <button type="button" title="移除头像" aria-label="移除头像"
        style="width:26px;height:30px;padding:0;border:0;background:transparent;color:var(--at-color-sub);font-size:20px;cursor:pointer">×</button>
      <style>
        @media (max-width: 540px) {
          .atk-main-editor > .atk-header:has(> .nightcord-guest-avatar) { flex-wrap: wrap; row-gap: 4px }
          .atk-main-editor > .atk-header .nightcord-guest-avatar ~ input { flex-basis: 40% }
          .atk-main-editor > .atk-header .nightcord-guest-avatar ~ .atk-name { flex-basis: calc(100% - 96px) }
        }
      </style>`
    const [file, choose, remove] = wrap.children
    const message = document.createElement('div')
    message.setAttribute('role', 'alert')
    message.style.cssText = 'color:var(--at-color-red,#c64747);font-size:13px;padding:0 14px'
    const initial = [...choose.childNodes]
    const preview = document.createElement('img')
    preview.alt = '游客头像预览'
    preview.style.cssText = 'display:block;width:32px;height:32px;object-fit:cover;border-radius:5px'
    let selected, processing
    function display(value) {
      message.textContent = ''
      selected = value
      if (value) preview.src = value
      else preview.removeAttribute('src')
      choose.replaceChildren(...(value ? [preview] : initial))
      choose.style.padding = value ? '0' : '0 8px'
      choose.style.borderStyle = value ? 'solid' : 'dashed'
      choose.title = value ? '更换头像' : '选择头像'
      choose.setAttribute('aria-label', choose.title)
      remove.style.display = value ? '' : 'none'
    }
    function update() {
      wrap.style.display = signedIn() ? 'none' : 'flex'
      if (signedIn()) {
        processing = null
        display(null)
      }
    }
    choose.onclick = () => file.click()
    remove.onclick = () => {
      processing = null
      display(null)
      choose.focus()
    }
    file.onchange = async () => {
      const image = file.files[0]
      file.value = ''
      if (!image || signedIn()) return
      processing = image
      message.textContent = '正在处理头像…'
      try {
        const thumbnail = await guestThumbnail(image)
        if (processing === image) display(thumbnail)
      } catch (error) {
        if (processing !== image) return
        display(null)
        message.textContent = error.name === 'Error' ? error.message : '无法读取这张图片，请重新选择'
      } finally {
        if (processing === image) processing = null
      }
    }
    display(null)
    update()
    const header = editor.getUI().$header
    header.prepend(wrap)
    header.after(message)
    ctx.on('user-changed', update)

    // 仅扩展当前编辑器新建评论和回复的请求，保留官方插件的登录、重试和错误处理。
    const getApi = options.getApi
    options.getApi = () => {
      const api = getApi()
      if (signedIn() || (!selected && !processing)) return api
      const create = api.comments.createComment.bind(api.comments)
      api.comments.createComment = async (body, ...args) => {
        if (processing) throw new Error('正在处理头像，请稍后再提交')
        if (signedIn() || !selected) return create(body, ...args)
        const avatar = selected
        const result = await create({ ...body, guest_avatar: avatar }, ...args)
        const item = result.data
        if (item.is_pending && item.auth_provider === 'guest' && item.avatar_url) {
          pending.set(item.avatar_url, avatar)
        }
        return result
      }
      return api
    }
    ctx.on('unmounted', () => {
      options.getApi = getApi
      processing = null
      pending.clear()
      message.remove()
      wrap.remove()
    })
  }

  plugins.NightcordSession = (ctx) => {
    const user = ctx.getUser()
    const server = ctx.getConf().server.replace(/\/$/, '')
    let active = user.getData().token

    // 只允许评论服务自己的头像路径，拒绝第三方链接、额外参数和非 UUID 文件名。
    const avatarRoot = new URL(server + '/api/avatars/', window.location.href).href
    const avatarId = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i
    function localAvatar(value) {
      if (typeof value !== 'string') return
      const prefix = value.startsWith('/api/avatars/') ? '/api/avatars/' : avatarRoot
      if (!value.startsWith(prefix)) return
      const id = value.slice(prefix.length)
      if (avatarId.test(id)) return avatarRoot + id
    }

    // 待审图片只在当前页面内预览，审核后重新读取服务端生成的缩略图。
    const pending = new Map()
    ctx.on('mounted', () => installGuestAvatar(ctx, pending))
    function avatarFor(data) {
      if (data.is_pending && data.auth_provider === 'guest') return pending.get(data.avatar_url)
      return localAvatar(data.avatar_url)
    }

    // 在 Artalk 创建图片时直接选用已知头像，避免先请求默认头像。
    const originalBuilder = ctx.getConf().avatarURLBuilder
    function fallbackAvatar(data) {
      if (originalBuilder) return originalBuilder(data)
      const { mirror, params } = ctx.getConf().gravatar
      return mirror.replace(/\/$/, '') + '/' + data.email_encrypted + '?' + params.replace(/^\?/, '')
    }
    ctx.updateConf({
      avatarURLBuilder: data => avatarFor(data) || fallbackAvatar(data)
    })

    // 用 Artalk 的徽章容器保留原有的置顶、邮箱验证等标记。
    function renderBadge(container, provider, name, afterName = false) {
      if (!container) return
      const old = container.querySelector('.nightcord-auth-badge')
      if (old && old.dataset.provider === provider) return
      old?.remove()
      // 图标文件名只使用服务端注册的短代号，显示名称仅作为文本。
      if (typeof provider !== 'string' || provider === 'unknown' || !/^[a-z][a-z0-9_-]{0,63}$/.test(provider)) return
      const label = provider === 'guest' ? '游客评论' : `通过 ${name || provider} 登录`
      const badge = document.createElement('span')
      badge.className = 'nightcord-auth-badge'
      badge.dataset.provider = provider
      badge.title = label
      badge.setAttribute('role', 'img')
      badge.setAttribute('aria-label', label)
      const mask = `url("${server}/artalk/icons/${provider}.svg") center / contain no-repeat`
      Object.assign(badge.style, {
        display: 'inline-block', width: '16px', height: '16px', flexShrink: '0',
        verticalAlign: 'middle', marginInline: afterName ? '6px 0' : '0 6px',
        backgroundColor: provider === 'guest' ? 'var(--at-color-sub, #828b96)' : 'var(--at-color-font, currentColor)',
        webkitMask: mask, mask
      })
      if (afterName) container.append(badge)
      else container.prepend(badge)
    }

    ctx.on('comment-rendered', comment => {
      const render = comment.getRender()
      const data = comment.getData()
      renderBadge(render.$headerBadgeWrap, data.auth_provider, data.auth_provider_name)
      const url = avatarFor(data)
      const image = render.$el.querySelector('.atk-avatar img')
      if (!url || !image || image.src !== url) return
      image.alt = ''
      image.referrerPolicy = 'no-referrer'
      image.style.objectFit = 'cover'
      image.addEventListener('error', () => {
        image.src = fallbackAvatar(data)
      }, { once: true })
    })

    // 官方插件刷新后只恢复基本资料。每个会话读取一次服务端状态，避免沿用上一位用户的图标。
    let editorToken, editorProvider, editorProviderName, editorAvatar
    function renderEditorIdentity() {
      const editor = ctx.inject('editor').getEl()
      const button = editor.querySelector('.atk-editor-user .atk-user-profile-btn')
      if (!button) return
      renderBadge(button, editorProvider, editorProviderName, true)
      const old = button.querySelector('.nightcord-user-avatar')
      if (old && old.src === editorAvatar) return
      old?.remove()
      if (!editorAvatar) return
      const image = document.createElement('img')
      image.className = 'nightcord-user-avatar'
      image.alt = ''
      image.referrerPolicy = 'no-referrer'
      image.style.cssText = 'width:24px;height:24px;flex-shrink:0;border-radius:50%;object-fit:cover;margin-right:8px'
      image.addEventListener('error', () => image.remove(), { once: true })
      image.src = editorAvatar
      button.prepend(image)
    }

    let welcome, welcomeTimer
    function clearWelcome() {
      clearTimeout(welcomeTimer)
      welcome?.remove()
    }
    ctx.on('unmounted', clearWelcome)
    async function syncEditor() {
      const token = user.getData().token
      if (token !== editorToken) {
        const signedIn = editorToken !== undefined && !editorToken && token
        clearWelcome()
        editorToken = token
        editorProvider = undefined
        editorProviderName = undefined
        editorAvatar = undefined
        if (token) {
          // 在等待新账号的状态时，先移除上一位用户的头像和标识。
          renderEditorIdentity()
          try {
            const { data } = await ctx.getApi().user.getUserStatus()
            if (ctx.isDestroyed() || token !== user.getData().token) return
            if (data.is_login) {
              editorProvider = data.auth_provider
              editorProviderName = data.auth_provider_name
              editorAvatar = localAvatar(data.avatar_url)
            }
            if (signedIn && editorProvider === 'qq') {
              welcome = document.createElement('div')
              welcome.setAttribute('role', 'status')
              welcome.textContent = '欢迎使用 QQ 登录。评论会公开显示昵称，点击昵称可以修改。'
              welcome.style.cssText = 'padding:8px 14px;font-size:13px;line-height:1.6;color:var(--at-color-font)'
              ctx.inject('editor').getEl().querySelector('.atk-editor-user-wrap')?.after(welcome)
              welcomeTimer = setTimeout(clearWelcome, 10000)
            }
          } catch {
            if (token === editorToken) editorToken = undefined
            return
          }
        }
      }
      queueMicrotask(() => {
        if (ctx.isDestroyed() || token !== user.getData().token) return
        renderEditorIdentity()
      })
    }
    ctx.on('mounted', syncEditor)
    ctx.on('user-changed', syncEditor)

    // 官方插件的资料页默认要求邮箱并显示改密入口。第三方登录可能没有邮箱。
    const layers = ctx.inject('layers').getEl()
    const observer = new MutationObserver(() => {
      // 并列展示各渠道时统一图标栏宽度，QQ 互联小图标保留原始尺寸。
      const methods = layers.querySelector('.atk-method-item[data-method="qq"]')?.parentElement
      methods?.querySelectorAll('.atk-method-icon').forEach(icon => {
        const qq = icon.closest('.atk-method-item').dataset.method === 'qq'
        Object.assign(icon.style, {
          width: '24px', height: '24px', marginRight: '14px',
          backgroundSize: qq ? '16px 16px' : '20px 20px'
        })
      })
      const form = layers.querySelector('form.atk-form input[name="link"]')?.form
      if (!form) return
      const email = form.querySelector('input[name="email"]')
      if (email) {
        email.readOnly = true
        email.required = false
      }
      form.querySelector('.atk-form-bottom')?.remove()
    })
    observer.observe(layers, { childList: true, subtree: true })
    ctx.on('unmounted', () => observer.disconnect())

    ctx.on('user-changed', () => {
      const previous = active
      active = user.getData().token
      if (!previous || active) return
      fetch(server + '/api/v2/auth/logout', {
        method: 'POST',
        headers: { Authorization: 'Bearer ' + previous },
        credentials: 'omit',
        redirect: 'error',
        keepalive: true
      }).then(response => {
        if (!response.ok && response.status !== 401) throw new Error()
      }).catch(() => console.warn('Nightcord 未能确认服务端会话已撤销'))
    })

    ctx.inject('apiHandlers').add('nightcord_session_expired', (response) => {
      active = ''
      user.update({ token: '', name: '', email: '', link: '', is_admin: false })
      // Artalk 会自动重试正常返回的处理器。只允许读请求重试。
      if (!response.can_retry) throw new Error(response.message)
    })
  }
})()
