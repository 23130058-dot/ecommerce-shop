import { useEffect, useMemo, useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { resolveProductImage } from '../components/home/productImageMap.js'
import Footer from '../components/layout/Footer.jsx'
import Header from '../components/layout/Header.jsx'
import { getStoredAuth } from '../services/authApi.js'
import { getAccountVerification, getAccountWallet } from '../services/accountApi.js'
import { checkoutCart, getCart, updateCartItem } from '../services/shoppingApi.js'
import { showToast } from '../services/toast.js'
import AppIcon from '../components/shared/AppIcon.jsx'

const DRAFT_KEY = 'lensrent.checkout-draft'
const DELIVERY_FEE = 50000

function money(value) {
  return `${Number(value || 0).toLocaleString('vi-VN')}đ`
}

function localDate(offset = 0) {
  const date = new Date()
  date.setDate(date.getDate() + offset)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

function readDraft() {
  try { return JSON.parse(sessionStorage.getItem(DRAFT_KEY) || 'null') || {} } catch { return {} }
}

function Stepper({ active }) {
  const steps = ['Xác nhận giỏ', 'Thanh toán', 'Hoàn tất']
  return <ol className="mx-auto mb-6 flex max-w-xl items-center justify-center">
    {steps.map((step, index) => <li className="flex flex-1 items-center last:flex-none" key={step}>
      <div className="flex items-center gap-2">
        <span className={`flex size-7 items-center justify-center rounded-full text-xs font-bold ${index < active ? 'bg-emerald-500 text-white' : index === active ? 'bg-[#ff5500] text-white' : 'border border-gray-300 bg-white text-gray-400'}`}>{index < active ? '✓' : index + 1}</span>
        <span className={`hidden text-xs font-bold uppercase sm:inline ${index === active ? 'text-[#ff5500]' : index < active ? 'text-emerald-600' : 'text-gray-400'}`}>{step}</span>
      </div>
      {index < steps.length - 1 && <span className="mx-3 h-px flex-1 bg-gray-200 sm:mx-5" />}
    </li>)}
  </ol>
}

function Panel({ title, children }) {
  return <section className="rounded-xl border border-gray-200 bg-white p-4 shadow-[0_2px_10px_rgba(15,23,42,0.025)] sm:p-5">
    <h2 className="border-l-2 border-[#ff5500] pl-3 text-base font-extrabold text-gray-900">{title}</h2>
    <div className="mt-4">{children}</div>
  </section>
}

function Field({ label, ...props }) {
  return <label className="block min-w-0 text-xs font-semibold text-gray-600">
    {label}
    <input {...props} className={`mt-1.5 h-10 w-full rounded-lg border border-gray-200 bg-gray-50 px-3 text-sm font-normal text-gray-800 outline-none placeholder:text-gray-400 focus:border-[#ff5500] focus:bg-white ${props.className || ''}`} />
  </label>
}

function Summary({ cart, deliveryMethod, onContinue, busy, onSubmitPayment, isPayment, paymentMethod, canRent, canPay = true, verificationLoading }) {
  const deliveryFee = deliveryMethod === 'HOME' ? DELIVERY_FEE : 0
  const total = Number(cart.rentalTotal || 0) + Number(cart.depositTotal || 0) + Number(cart.serviceFee || 0) + deliveryFee
  return <aside className="h-fit rounded-xl border border-gray-200 bg-white p-4 shadow-[0_2px_10px_rgba(15,23,42,0.025)] sm:p-5">
    <div className="flex items-center justify-between"><h2 className="text-base font-extrabold">Tóm tắt đơn hàng</h2><span className="rounded bg-gray-100 px-2 py-1 text-xs font-bold text-gray-600">{cart.items.length} thiết bị</span></div>
    <div className="mt-4 max-h-64 space-y-3 overflow-y-auto">
      {cart.items.map((item) => <div className="flex gap-3" key={item.id}>
        <div className="flex size-12 shrink-0 items-center justify-center rounded-lg bg-gray-50 p-1"><img alt="" className="max-h-full max-w-full object-contain" src={resolveProductImage(item.imageKey)} /></div>
        <div className="min-w-0 flex-1"><p className="line-clamp-2 text-xs font-bold text-gray-800">{item.name}</p><p className="mt-1 text-xs text-gray-400">{item.quantity} máy · {item.startDate || 'Chưa chọn ngày'} – {item.endDate || 'Chưa chọn ngày'}</p></div>
        <span className="shrink-0 text-xs font-bold text-gray-800">{money(Number(item.price) * Number(item.quantity) * Math.max(1, Math.ceil((new Date(`${item.endDate || localDate(1)}T00:00:00`) - new Date(`${item.startDate || localDate()}T00:00:00`)) / 86400000)))}</span>
      </div>)}
    </div>
    <div className="my-4 border-t border-gray-100" />
    <div className="space-y-2 text-sm">
      {Number(cart.studentDiscountAmount) > 0 ? <>
        <div className="flex justify-between gap-3 text-gray-500"><span>Tạm tính tiền thuê</span><b className="text-gray-800">{money(cart.rentalSubtotal)}</b></div>
        <div className="flex justify-between gap-3 text-emerald-700"><span>Ưu đãi học sinh / sinh viên (15%)</span><b>−{money(cart.studentDiscountAmount)}</b></div>
        <div className="flex justify-between gap-3 text-gray-500"><span>Tiền thuê sau ưu đãi</span><b className="text-gray-800">{money(cart.rentalTotal)}</b></div>
      </> : <div className="flex justify-between gap-3 text-gray-500"><span>Tạm tính tiền thuê</span><b className="text-gray-800">{money(cart.rentalTotal)}</b></div>}
      <div className="flex justify-between gap-3 text-gray-500"><span>Tiền cọc thiết bị</span><b className="text-gray-800">{money(cart.depositTotal)}</b></div>
      <div className="flex justify-between gap-3 text-gray-500"><span>Phí dịch vụ (5%)</span><b className="text-gray-800">{money(cart.serviceFee)}</b></div>
      <div className="flex justify-between gap-3 text-gray-500"><span>Phí vận chuyển</span><b className={deliveryFee ? 'text-gray-800' : 'text-emerald-600'}>{deliveryFee ? money(deliveryFee) : 'Miễn phí'}</b></div>
    </div>
    <div className="mt-4 flex items-end justify-between border-t border-gray-100 pt-4"><span className="text-sm font-bold">Tổng thanh toán</span><span className="text-xl font-extrabold text-[#ff5500]">{money(total)}</span></div>
    <p className="mt-1 text-right text-xs text-gray-400">Đã bao gồm tiền cọc {money(cart.depositTotal)}</p>
    {!canRent ? <Link className="mt-4 flex min-h-11 w-full items-center justify-center rounded-lg bg-amber-700 px-4 py-3 text-center text-sm font-bold text-white transition hover:bg-amber-800" to="/account/settings/verification">{verificationLoading ? 'Đang kiểm tra CCCD…' : 'Xác minh CCCD để tiếp tục'}</Link> : isPayment ? <>
      <button className="mt-4 flex min-h-11 w-full items-center justify-center gap-2 rounded-lg bg-[#ff5500] px-4 py-3 text-sm font-bold text-white transition hover:bg-orange-600 disabled:cursor-not-allowed disabled:bg-gray-300" disabled={busy || !canPay} onClick={onSubmitPayment} type="button">{busy ? 'Đang tạo giao dịch…' : paymentMethod === 'WALLET' && !canPay ? 'Kiểm tra số dư ví' : paymentMethod === 'WALLET' ? 'Thanh toán bằng ví →' : 'Thanh toán qua ZaloPay →'}</button>
    </> : <button className="mt-4 flex min-h-11 w-full items-center justify-center gap-2 rounded-lg bg-[#ff5500] px-4 py-3 text-sm font-bold text-white transition hover:bg-orange-600 disabled:bg-gray-300" disabled={busy} onClick={onContinue} type="button">Tiếp tục thanh toán →</button>}
    <Link className="mt-3 block text-center text-xs font-medium text-gray-500 hover:text-[#ff5500]" to="/cart">Quay lại giỏ hàng</Link>
  </aside>
}

export default function CheckoutPage() {
  const location = useLocation()
  const navigate = useNavigate()
  const auth = getStoredAuth()
  const isPayment = location.pathname.endsWith('/payment')
  const [cart, setCart] = useState({ items: [], rentalSubtotal: 0, studentDiscountAmount: 0, studentDiscountEligible: false, rentalTotal: 0, depositTotal: 0, serviceFee: 0, total: 0 })
  const [verification, setVerification] = useState(null)
  const [verificationLoading, setVerificationLoading] = useState(true)
  const [verificationError, setVerificationError] = useState('')
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [walletOverview, setWalletOverview] = useState(null)
  const [walletError, setWalletError] = useState('')
  const [draft, setDraft] = useState(() => {
    const saved = readDraft()
    return {
      startDate: localDate(1), endDate: localDate(4), deliveryMethod: 'HOME', deliveryAddress: '', district: '', city: '',
      contactName: auth?.user?.fullName || '', contactPhone: auth?.user?.phone || '', contactEmail: auth?.user?.email || '',
      ...saved,
      paymentMethod: ['WALLET', 'ZALOPAY'].includes(saved.paymentMethod) ? saved.paymentMethod : 'ZALOPAY',
    }
  })

  useEffect(() => {
    const controller = new AbortController()
    getCart({ signal: controller.signal })
      .then((loadedCart) => {
        if (controller.signal.aborted) return
        setCart(loadedCart)
        const saved = readDraft()
        const firstItem = loadedCart.items?.[0]
        setDraft((current) => ({
          ...current,
          startDate: saved.startDate || firstItem?.startDate || current.startDate,
          endDate: saved.endDate || firstItem?.endDate || current.endDate,
        }))
      })
      .catch((loadError) => { if (loadError.name !== 'AbortError') setError(loadError.message) })
      .finally(() => { if (!controller.signal.aborted) setLoading(false) })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    let active = true
    getAccountVerification()
      .then((result) => { if (active) setVerification(result) })
      .catch((requestError) => { if (active) setVerificationError(requestError.message) })
      .finally(() => { if (active) setVerificationLoading(false) })
    return () => { active = false }
  }, [])

  useEffect(() => {
    if (!isPayment || !auth?.accessToken) return undefined
    let active = true
    getAccountWallet().then((overview) => { if (active) setWalletOverview(overview) })
      .catch((loadError) => { if (active) setWalletError(loadError.message) })
    return () => { active = false }
  }, [isPayment, auth?.accessToken])

  const minEndDate = useMemo(() => {
    const start = draft.startDate ? new Date(`${draft.startDate}T12:00:00`) : new Date()
    start.setDate(start.getDate() + 1)
    return `${start.getFullYear()}-${String(start.getMonth() + 1).padStart(2, '0')}-${String(start.getDate()).padStart(2, '0')}`
  }, [draft.startDate])

  if (!auth) return <Navigate to="/login" replace state={{ from: location }} />
  if (isPayment && !readDraft().startDate) return <Navigate to="/checkout" replace />

  const identityVerified = verification?.identityStatus === 'APPROVED'
  const walletRequiredAmount = Number(cart.rentalTotal || 0) + Number(cart.depositTotal || 0) + Number(cart.serviceFee || 0) + (draft.deliveryMethod === 'HOME' ? DELIVERY_FEE : 0)
  const walletCanPay = draft.paymentMethod !== 'WALLET' || Boolean(walletOverview && !walletError && Number(walletOverview.availableBalance) >= walletRequiredAmount)

  const updateDraft = (key, value) => setDraft((current) => ({ ...current, [key]: value }))
  const selectPaymentMethod = (paymentMethod) => {
    const updatedDraft = { ...draft, paymentMethod }
    setDraft(updatedDraft)
    sessionStorage.setItem(DRAFT_KEY, JSON.stringify(updatedDraft))
  }

  const continueToPayment = async (event) => {
    event.preventDefault()
    if (!identityVerified) { showToast('Cần gửi CCCD và chờ Admin duyệt trước khi đặt thuê.', 'warning'); return }
    if (!cart.items.length) { showToast('Giỏ hàng đang trống.', 'warning'); return }
    if (!draft.startDate || !draft.endDate || draft.endDate <= draft.startDate) { showToast('Vui lòng chọn ngày kết thúc sau ngày bắt đầu.', 'warning'); return }
    if (!draft.contactName.trim() || !draft.contactPhone.trim()) { showToast('Vui lòng nhập họ tên và số điện thoại người thuê.', 'warning'); return }
    if (draft.deliveryMethod === 'HOME' && !draft.deliveryAddress.trim()) { showToast('Vui lòng nhập địa chỉ giao hàng.', 'warning'); return }
    setBusy(true)
    try {
      await Promise.all(cart.items.map((item) => updateCartItem(item.id, {
        quantity: item.quantity,
        startDate: draft.startDate,
        endDate: draft.endDate,
      })))
      const updatedCart = await getCart()
      setCart(updatedCart)
      sessionStorage.setItem(DRAFT_KEY, JSON.stringify(draft))
      navigate('/checkout/payment')
    } catch (actionError) {
      showToast(actionError.message, 'error')
    } finally {
      setBusy(false)
    }
  }

  const submitPayment = async () => {
    if (!identityVerified) { showToast('Cần gửi CCCD và chờ Admin duyệt trước khi thanh toán.', 'warning'); return }
    if (draft.paymentMethod === 'WALLET' && walletError) { showToast(walletError, 'error'); return }
    if (draft.paymentMethod === 'WALLET' && !walletOverview) { showToast('Chưa tải được số dư ví. Vui lòng thử lại.', 'warning'); return }
    if (draft.paymentMethod === 'WALLET' && Number(walletOverview.availableBalance) < walletRequiredAmount) { showToast('Số dư ví không đủ cho tiền thuê, tiền cọc và phí vận chuyển.', 'warning'); return }
    setBusy(true)
    try {
      const result = await checkoutCart({
        deliveryMethod: draft.deliveryMethod,
        deliveryAddress: draft.deliveryMethod === 'HOME' ? draft.deliveryAddress.trim() : null,
        district: draft.deliveryMethod === 'HOME' ? draft.district.trim() : null,
        city: draft.deliveryMethod === 'HOME' ? draft.city.trim() : null,
        contactName: draft.contactName.trim(),
        contactPhone: draft.contactPhone.trim(),
        contactEmail: draft.contactEmail.trim(),
        paymentMethod: draft.paymentMethod,
      })
      if (draft.paymentMethod === 'ZALOPAY' && result.paymentUrl) {
        window.location.assign(result.paymentUrl)
        return
      }
      navigate(`/checkout/complete/${result.rentalId}`, { state: { created: true } })
    } catch (actionError) {
      showToast(actionError.message, 'error')
    } finally {
      setBusy(false)
    }
  }

  return <div className="flex min-h-screen flex-col bg-[#f7f9fc] text-gray-900">
    <Header />
    <main className="mx-auto min-h-[560px] w-full max-w-[1120px] flex-1 px-4 py-5 sm:px-6 lg:px-8">
      <Stepper active={isPayment ? 1 : 0} />
      {!identityVerified && <div className="mb-5 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3.5 text-sm text-amber-900"><div><p className="font-bold">Cần Admin duyệt CCCD để đặt thuê</p><p className="mt-1 text-xs leading-5">Tải giấy tờ trong cài đặt tài khoản. Sau khi được duyệt, bạn có thể tiếp tục đơn này.{verificationError ? ` ${verificationError}` : ''}</p></div><Link className="inline-flex min-h-10 shrink-0 items-center rounded-lg bg-amber-700 px-3.5 text-xs font-bold text-white hover:bg-amber-800" to="/account/settings/verification">{verificationLoading ? 'Đang kiểm tra…' : 'Xác minh CCCD'}</Link></div>}
      {loading ? <div className="rounded-xl border border-gray-200 bg-white px-5 py-16 text-center text-sm text-gray-500">Đang tải giỏ hàng…</div> : error && !cart.items.length ? <div className="rounded-xl border border-red-200 bg-white px-5 py-12 text-center text-sm text-red-700">{error}<p className="mt-4"><Link className="font-bold text-[#ff5500]" to="/cart">Quay lại giỏ hàng</Link></p></div> : isPayment ? (
        <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1.45fr)_minmax(320px,0.78fr)]">
          <div>
            <Link className="mb-3 inline-flex text-sm text-gray-500 hover:text-[#ff5500]" to="/checkout">← Quay lại thông tin thuê</Link>
            <Panel title="Phương thức thanh toán">
              <div className="space-y-3">
                <button aria-pressed={draft.paymentMethod === 'WALLET'} className={`w-full rounded-xl border p-4 text-left transition ${draft.paymentMethod === 'WALLET' ? 'border-[#ff5500] bg-orange-50/50 ring-2 ring-orange-100' : 'border-gray-200 hover:border-gray-300'}`} onClick={() => selectPaymentMethod('WALLET')} type="button"><span className="flex items-center justify-between gap-3"><span><b className="block text-sm text-gray-900">Ví LensRent</b><span className="mt-1 block text-xs leading-5 text-gray-500">Số dư khả dụng: {walletOverview ? money(walletOverview.availableBalance) : 'Đang tải…'}</span></span><span className={`size-4 shrink-0 rounded-full border ${draft.paymentMethod === 'WALLET' ? 'border-[5px] border-orange-500' : 'border-gray-300'}`} /></span></button>
                <button aria-pressed={draft.paymentMethod === 'ZALOPAY'} className={`w-full rounded-xl border p-4 text-left transition ${draft.paymentMethod === 'ZALOPAY' ? 'border-[#0068ff] bg-blue-50/50 ring-2 ring-blue-100' : 'border-gray-200 hover:border-gray-300'}`} onClick={() => selectPaymentMethod('ZALOPAY')} type="button"><span className="flex items-center justify-between gap-3"><span><b className="block text-sm text-gray-900">ZaloPay Sandbox</b><span className="mt-1 block text-xs leading-5 text-gray-500">Thanh toán trực tiếp đơn thuê. Sau khi ZaloPay xác nhận, đơn mới được chuyển tới owner.</span></span><span className={`size-4 shrink-0 rounded-full border ${draft.paymentMethod === 'ZALOPAY' ? 'border-[5px] border-blue-600' : 'border-gray-300'}`} /></span></button>
              </div>
              {walletError && <p className="mt-3 rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-xs text-red-700">{walletError}</p>}
              {draft.paymentMethod === 'WALLET' && walletOverview && Number(walletOverview.availableBalance) < walletRequiredAmount && <p className="mt-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2.5 text-xs leading-5 text-amber-800">Số dư ví chưa đủ cho cả phí vận chuyển. <Link className="font-bold underline" to="/account/settings/payments">Nạp qua ZaloPay Sandbox trong Cài đặt tài khoản</Link>, rồi quay lại thanh toán.</p>}
              <div className="mt-5 rounded-lg border border-orange-100 bg-[#fff6ee] p-4 text-sm leading-6 text-orange-900"><b className="text-[#ed4b0a]">Lưu ý về tiền đặt cọc</b><p className="mt-1">Tiền cọc được ghi nhận trong đơn và hoàn lại sau khi thiết bị được bàn giao, kiểm tra.</p></div>
            </Panel>
          </div>
          <Summary cart={cart} deliveryMethod={draft.deliveryMethod} isPayment onSubmitPayment={submitPayment} busy={busy} paymentMethod={draft.paymentMethod} canRent={identityVerified} canPay={walletCanPay} verificationLoading={verificationLoading} />
        </div>
      ) : (
        <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1.45fr)_minmax(320px,0.78fr)]">
          <form className="space-y-4" onSubmit={continueToPayment}>
            <Panel title="Thời gian thuê thiết bị">
              <div className="grid gap-3 sm:grid-cols-2">
                <Field label="Ngày nhận thiết bị" min={localDate()} onChange={(event) => updateDraft('startDate', event.target.value)} required type="date" value={draft.startDate} />
                <Field label="Ngày trả thiết bị" min={minEndDate} onChange={(event) => updateDraft('endDate', event.target.value)} required type="date" value={draft.endDate} />
              </div>
              <p className="mt-3 rounded-lg bg-orange-50 px-3 py-2.5 text-xs leading-5 text-orange-800">Thời gian thuê sẽ được áp dụng cho tất cả thiết bị trong giỏ hàng. Vui lòng kiểm tra ngày trả trước khi tiếp tục.</p>
            </Panel>

            <Panel title="Phương thức nhận hàng">
              <div className="grid gap-3 sm:grid-cols-2">
                <button aria-pressed={draft.deliveryMethod === 'HOME'} className={`rounded-lg border p-4 text-left transition ${draft.deliveryMethod === 'HOME' ? 'border-[#ff5500] bg-orange-50/40' : 'border-gray-200 hover:border-gray-300'}`} onClick={() => updateDraft('deliveryMethod', 'HOME')} type="button"><span className="flex items-center gap-2 text-sm font-bold"><AppIcon className="size-4 text-gray-500" name="truck" /> Giao hàng tận nơi</span><span className="mt-1 block text-xs leading-5 text-gray-500">Giao hàng nhanh trong 2–4 giờ tại TP. Hồ Chí Minh.</span><span className="mt-2 block text-xs font-bold text-[#ed4b0a]">{money(DELIVERY_FEE)}</span></button>
                <button aria-pressed={draft.deliveryMethod === 'STORE'} className={`rounded-lg border p-4 text-left transition ${draft.deliveryMethod === 'STORE' ? 'border-[#ff5500] bg-orange-50/40' : 'border-gray-200 hover:border-gray-300'}`} onClick={() => updateDraft('deliveryMethod', 'STORE')} type="button"><span className="flex items-center gap-2 text-sm font-bold"><AppIcon className="size-4 text-gray-500" name="store" /> Nhận tại cửa hàng</span><span className="mt-1 block text-xs leading-5 text-gray-500">Nhận thiết bị tại cửa hàng LensRent, Quận 1.</span><span className="mt-2 block text-xs font-bold text-emerald-600">Miễn phí</span></button>
              </div>
              {draft.deliveryMethod === 'HOME' && <div className="mt-4 grid gap-3 sm:grid-cols-2">
                <Field className="sm:col-span-2" label="Địa chỉ giao hàng" onChange={(event) => updateDraft('deliveryAddress', event.target.value)} placeholder="Số nhà, tên đường, phường/xã..." required value={draft.deliveryAddress} />
                <Field label="Quận / huyện" onChange={(event) => updateDraft('district', event.target.value)} placeholder="Quận 1" value={draft.district} />
                <Field label="Thành phố" onChange={(event) => updateDraft('city', event.target.value)} placeholder="Hồ Chí Minh" value={draft.city} />
              </div>}
            </Panel>

            <Panel title="Thông tin người thuê">
              <div className="grid gap-3 sm:grid-cols-2">
                <Field label="Họ và tên" onChange={(event) => updateDraft('contactName', event.target.value)} placeholder="Nguyễn Văn A" required value={draft.contactName} />
                <Field label="Số điện thoại" onChange={(event) => updateDraft('contactPhone', event.target.value)} placeholder="098 123 4567" required type="tel" value={draft.contactPhone} />
                <Field className="sm:col-span-2" label="Địa chỉ email" onChange={(event) => updateDraft('contactEmail', event.target.value)} placeholder="email@example.com" type="email" value={draft.contactEmail} />
              </div>
              <p className="mt-4 rounded-lg border border-orange-100 bg-[#fff6ee] px-3 py-3 text-xs leading-5 text-orange-900"><b className="text-[#ed4b0a]">Xác minh đơn hàng</b><br />Thông tin liên hệ được dùng để xác nhận lịch thuê và thông báo tình trạng thiết bị.</p>
            </Panel>
            <div className="grid gap-3 sm:grid-cols-3">
              <div className="rounded-xl border border-gray-200 bg-white p-4"><p className="flex items-center gap-2 text-sm font-bold"><AppIcon className="size-4 text-gray-500" name="shield" /> Chính sách cọc</p><p className="mt-1 text-xs leading-5 text-gray-500">Tiền đặt cọc sẽ được hoàn lại sau khi thiết bị được trả và kiểm tra.</p></div>
              <div className="rounded-xl border border-gray-200 bg-white p-4"><p className="flex items-center gap-2 text-sm font-bold"><AppIcon className="size-4 text-gray-500" name="calendar" /> Thay đổi lịch thuê</p><p className="mt-1 text-xs leading-5 text-gray-500">Liên hệ hỗ trợ để điều chỉnh lịch thuê trước thời điểm nhận máy.</p></div>
              <div className="rounded-xl border border-gray-200 bg-white p-4"><p className="flex items-center gap-2 text-sm font-bold"><AppIcon className="size-4 text-gray-500" name="chat" /> Hỗ trợ kỹ thuật</p><p className="mt-1 text-xs leading-5 text-gray-500">Đội ngũ LensRent hỗ trợ trong suốt thời gian thuê thiết bị.</p></div>
            </div>
            <button className="min-h-11 w-full rounded-lg bg-[#ff5500] px-4 py-3 text-sm font-bold text-white transition hover:bg-orange-600 lg:hidden" disabled={busy} type="submit">{busy ? 'Đang lưu thông tin…' : 'Tiếp tục thanh toán →'}</button>
          </form>
          <div className="lg:sticky lg:top-5"><Summary cart={cart} deliveryMethod={draft.deliveryMethod} isPayment={false} onContinue={continueToPayment} busy={busy} canRent={identityVerified} verificationLoading={verificationLoading} /></div>
        </div>
      )}
    </main>
    <Footer />
  </div>
}
