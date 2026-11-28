let googleScriptPromise

function loadGoogleIdentity() {
  if (window.google?.accounts?.id) return Promise.resolve(window.google.accounts.id)
  if (googleScriptPromise) return googleScriptPromise

  googleScriptPromise = new Promise((resolve, reject) => {
    const existing = document.querySelector('script[data-google-identity]')
    const script = existing || document.createElement('script')
    const onLoad = () => window.google?.accounts?.id
      ? resolve(window.google.accounts.id)
      : reject(new Error('Không tải được dịch vụ đăng nhập Google.'))
    const onError = () => reject(new Error('Không thể kết nối dịch vụ đăng nhập Google.'))

    if (!existing) {
      script.src = 'https://accounts.google.com/gsi/client'
      script.async = true
      script.defer = true
      script.dataset.googleIdentity = 'true'
      script.addEventListener('load', onLoad, { once: true })
      script.addEventListener('error', onError, { once: true })
      document.head.appendChild(script)
    } else {
      script.addEventListener('load', onLoad, { once: true })
      script.addEventListener('error', onError, { once: true })
      if (window.google?.accounts?.id) onLoad()
    }
  }).catch((error) => {
    googleScriptPromise = null
    throw error
  })

  return googleScriptPromise
}

export async function requestGoogleCredential() {
  const clientId = import.meta.env.VITE_GOOGLE_CLIENT_ID?.trim()
  if (!clientId) {
    throw new Error('Đăng nhập Google chưa được cấu hình. Hãy đặt VITE_GOOGLE_CLIENT_ID cho frontend.')
  }

  const googleIdentity = await loadGoogleIdentity()
  return new Promise((resolve, reject) => {
    let settled = false
    const finish = (callback, value) => {
      if (settled) return
      settled = true
      window.clearTimeout(timeout)
      callback(value)
    }
    const timeout = window.setTimeout(() => finish(reject, new Error('Đăng nhập Google đã hết thời gian. Hãy thử lại.')), 90_000)

    googleIdentity.initialize({
      client_id: clientId,
      auto_select: false,
      cancel_on_tap_outside: true,
      callback: (response) => response.credential
        ? finish(resolve, response.credential)
        : finish(reject, new Error('Google không trả về thông tin đăng nhập.')),
    })
    googleIdentity.prompt((notification) => {
      if (notification.isNotDisplayed?.()) {
        const reason = notification.getNotDisplayedReason?.()
        finish(reject, new Error(reason === 'browser_not_supported'
          ? 'Trình duyệt hiện tại không hỗ trợ đăng nhập Google kiểu này.'
          : 'Google không hiển thị cửa sổ đăng nhập. Hãy cho phép pop-up/cookie rồi thử lại.'))
      } else if (notification.isSkippedMoment?.()) {
        finish(reject, new Error('Bạn đã đóng đăng nhập Google.'))
      }
    })
  })
}
