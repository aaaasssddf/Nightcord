// Waline 3.18 的手机登录和资料页会把令牌放进地址栏。手机也用登录窗口，资料仅作展示。
(() => {
  const script = document.currentScript
  const server = new URL('../', script.src)
  const site = script.dataset.site
  const login = new URL(site ? 'waline/' + encodeURIComponent(site) + '/ui/login' : 'ui/login', server)
  login.searchParams.set('origin', location.origin)
  const mobile = /Android|webOS|iPhone|iPad|iPod|BlackBerry|IEMobile|Opera Mini/i.test(navigator.userAgent)
  const key = 'WALINE_USER'
  let popup

  document.addEventListener('click', event => {
    if (!event.target.closest('[data-waline]')) return
    if (event.target.closest('.wl-logout-btn')) {
      const token = JSON.parse(localStorage.getItem(key) || '{}').token
      if (token) fetch(new URL('api/auth/logout', server), {
        method: 'POST', headers: { Authorization: 'Bearer ' + token },
        credentials: 'omit', redirect: 'error', keepalive: true
      }).catch(() => console.warn('未能确认登录会话已撤销'))
      return
    }
    if (event.target.closest('.wl-login-nick')) {
      event.preventDefault()
      event.stopPropagation()
    } else if (mobile && event.target.closest('.wl-footer button.wl-btn[type="button"]')) {
      event.preventDefault()
      event.stopPropagation()
      popup = window.open(login.href, '_blank')
      if (!popup) alert('请允许打开登录窗口后重试。')
    }
  }, true)

  window.addEventListener('message', event => {
    if (!document.querySelector('[data-waline]')) return
    const message = event.data
    if (message?.type !== 'userInfo' && message?.type !== 'profile') return
    if (message.type === 'profile' || event.origin !== server.origin || !message.data?.token) {
      event.stopImmediatePropagation()
      return
    }
    // 桌面端由 Waline 自己接收 userInfo。手机端同步它的本地状态，保持当前草稿。
    if (!mobile) return
    event.stopImmediatePropagation()
    if (!popup || event.source !== popup) return
    const newValue = JSON.stringify(message.data)
    localStorage.setItem(key, newValue)
    window.dispatchEvent(new StorageEvent('storage', { key, newValue, storageArea: localStorage }))
    popup.close()
    popup = null
  }, true)
})()
