import { useState } from 'react'
import { Link } from 'react-router-dom'
import Footer from '../components/layout/Footer.jsx'
import { confirmPasswordReset, requestPasswordReset } from '../services/authApi.js'
import { showToast } from '../services/toast.js'

const inputClass = 'mt-2 h-11 w-full rounded-lg border border-gray-200 bg-white px-4 text-sm text-gray-800 outline-none transition placeholder:text-gray-400 focus:border-[#ff5500] focus:ring-2 focus:ring-orange-100'

export default function ForgotPasswordPage() {
  const [step, setStep] = useState('email')
  const [email, setEmail] = useState('')
  const [code, setCode] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [busy, setBusy] = useState(false)

  const sendCode = async (event) => {
    event.preventDefault()
    setBusy(true)
    try {
      const result = await requestPasswordReset(email.trim())
      setStep('code')
      showToast(result.message, 'success')
    } catch (error) {
      showToast(error.message, 'error')
    } finally {
      setBusy(false)
    }
  }

  const resetPassword = async (event) => {
    event.preventDefault()
    setBusy(true)
    try {
      const result = await confirmPasswordReset({ email: email.trim(), code, newPassword })
      showToast(result.message, 'success')
      setStep('done')
    } catch (error) {
      showToast(error.message, 'error')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex min-h-screen flex-col bg-[#f8fafc] font-sans text-gray-900">
      <main className="flex flex-1 items-center justify-center px-5 py-12">
        <section className="w-full max-w-[480px] rounded-2xl border border-gray-100 bg-white p-7 shadow-sm sm:p-9">
          <Link className="text-sm font-bold tracking-tight text-[#ff5500]" to="/">LensRent</Link>
          {step === 'done' ? <>
            <div className="mt-8 flex size-12 items-center justify-center rounded-full bg-emerald-50 text-xl text-emerald-600">✓</div>
            <h1 className="mt-5 text-2xl font-bold">Mật khẩu đã được cập nhật</h1>
            <p className="mt-2 text-sm leading-6 text-gray-500">Bạn có thể đăng nhập bằng mật khẩu mới.</p>
            <Link className="mt-7 flex h-11 items-center justify-center rounded-lg bg-[#ff5500] text-sm font-bold text-white hover:bg-orange-600" to="/login">Quay lại đăng nhập</Link>
          </> : <>
            <h1 className="mt-8 text-2xl font-bold">Quên mật khẩu?</h1>
            <p className="mt-2 text-sm leading-6 text-gray-500">Nhập email tài khoản. Mã xác minh sẽ được gửi qua SMS đến số điện thoại đã xác minh, hoặc qua email nếu tài khoản chưa có số điện thoại xác minh.</p>
            {step === 'email' ? <form className="mt-7" onSubmit={sendCode}>
              <label className="block text-xs font-bold uppercase tracking-wide text-gray-600" htmlFor="reset-email">Email tài khoản</label>
              <input autoComplete="email" className={inputClass} id="reset-email" maxLength={255} onChange={(event) => setEmail(event.target.value)} placeholder="vidu@email.com" required type="email" value={email} />
              <button className="mt-5 h-11 w-full rounded-lg bg-[#ff5500] text-sm font-bold text-white transition hover:bg-orange-600 disabled:opacity-60" disabled={busy} type="submit">{busy ? 'Đang gửi mã…' : 'Gửi mã xác minh'}</button>
            </form> : <form className="mt-7 space-y-4" onSubmit={resetPassword}>
              <div className="rounded-lg border border-blue-100 bg-blue-50 px-3 py-3 text-xs leading-5 text-blue-800">Nếu tài khoản tồn tại, hãy kiểm tra SMS hoặc email đã xác minh. Mã có hiệu lực trong 10 phút.</div>
              <label className="block text-xs font-bold uppercase tracking-wide text-gray-600" htmlFor="reset-code">Mã xác minh 6 số
                <input autoComplete="one-time-code" className={inputClass} id="reset-code" inputMode="numeric" maxLength={6} onChange={(event) => setCode(event.target.value.replace(/\D/g, '').slice(0, 6))} placeholder="000000" required value={code} />
              </label>
              <label className="block text-xs font-bold uppercase tracking-wide text-gray-600" htmlFor="reset-password">Mật khẩu mới
                <input autoComplete="new-password" className={inputClass} id="reset-password" minLength={8} maxLength={72} onChange={(event) => setNewPassword(event.target.value)} placeholder="Tối thiểu 8 ký tự" required type="password" value={newPassword} />
              </label>
              <button className="h-11 w-full rounded-lg bg-[#ff5500] text-sm font-bold text-white transition hover:bg-orange-600 disabled:opacity-60" disabled={busy || code.length !== 6} type="submit">{busy ? 'Đang cập nhật…' : 'Đặt lại mật khẩu'}</button>
              <button className="w-full py-2 text-xs font-semibold text-[#ff5500] disabled:opacity-60" disabled={busy} onClick={sendCode} type="button">Gửi mã mới</button>
            </form>}
            <Link className="mt-6 block text-center text-sm font-semibold text-gray-500 hover:text-[#ff5500]" to="/login">← Quay lại đăng nhập</Link>
          </>}
        </section>
      </main>
      <Footer />
    </div>
  )
}
