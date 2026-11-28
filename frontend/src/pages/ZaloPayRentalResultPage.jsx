import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { confirmZaloPayRentalPayment, getZaloPayRentalPaymentStatus } from '../services/shoppingApi.js'

function redirectPayload(search) {
  const params = new URLSearchParams(search)
  const names = ['appid', 'apptransid', 'pmcid', 'bankcode', 'amount', 'discountamount', 'status', 'checksum']
  if (!names.every((name) => params.has(name))) return null
  return {
    appId: params.get('appid'), appTransId: params.get('apptransid'), pmcId: params.get('pmcid'),
    bankCode: params.get('bankcode'), amount: params.get('amount'), discountAmount: params.get('discountamount'),
    status: params.get('status'), checksum: params.get('checksum'),
  }
}

export default function ZaloPayRentalResultPage() {
  const location = useLocation()
  const [payment, setPayment] = useState(null)
  const [error, setError] = useState('')
  const [checking, setChecking] = useState(true)

  useEffect(() => {
    let active = true
    let timer
    const redirect = redirectPayload(location.search)
    const orderId = new URLSearchParams(location.search).get('apptransid')
    if (!orderId) {
      setError('Không tìm thấy mã giao dịch ZaloPay trong đường dẫn trả về.')
      setChecking(false)
      return () => { active = false }
    }

    const check = async (includeRedirect, remaining = 6) => {
      try {
        const result = includeRedirect && redirect
          ? await confirmZaloPayRentalPayment(redirect)
          : await getZaloPayRentalPaymentStatus(orderId)
        if (!active) return
        setPayment(result)
        setChecking(false)
        if (result.status === 'PENDING' && remaining > 0) {
          setChecking(true)
          timer = window.setTimeout(() => check(false, remaining - 1), 2500)
        }
      } catch (requestError) {
        if (!active) return
        setError(requestError.message)
        setChecking(false)
      }
    }

    check(true)
    return () => { active = false; window.clearTimeout(timer) }
  }, [location.search])

  const completed = payment?.status === 'COMPLETED'
  const failed = payment?.status === 'FAILED'

  return (
    <main className="flex min-h-[70vh] items-center justify-center bg-[#f8fafc] px-5 py-12">
      <section className="w-full max-w-lg rounded-2xl border border-gray-100 bg-white p-8 text-center shadow-sm">
        <div className={`mx-auto flex size-14 items-center justify-center rounded-full text-2xl font-bold ${completed ? 'bg-emerald-50 text-emerald-600' : failed || error ? 'bg-red-50 text-red-600' : 'bg-blue-50 text-blue-600'}`}>
          {completed ? '✓' : failed || error ? '!' : '…'}
        </div>
        <h1 className="mt-5 text-2xl font-bold text-gray-900">{completed ? 'Thanh toán thành công' : failed ? 'Giao dịch chưa hoàn tất' : error ? 'Chưa xác minh được giao dịch' : 'Đang xác minh thanh toán'}</h1>
        <p className="mt-2 text-sm leading-6 text-gray-500">
          {completed ? 'ZaloPay đã xác nhận giao dịch. Đơn thuê đã được ghi nhận và thông báo tới owner.'
            : failed ? 'Giao dịch không hoàn tất. Đơn thuê đã được hủy và số lượng thiết bị được trả lại.'
              : error || 'LensRent đang đối chiếu trạng thái với ZaloPay Sandbox. Vui lòng giữ trang này mở trong giây lát.'}
        </p>
        {checking && <div className="mx-auto mt-5 size-6 animate-spin rounded-full border-2 border-gray-200 border-t-[#ff5500]" />}
        {payment?.orderId && <p className="mt-5 text-xs text-gray-400">Mã giao dịch: {payment.orderId}</p>}
        <div className="mt-7 flex flex-col justify-center gap-3 sm:flex-row">
          {completed && payment?.rentalId && <Link className="rounded-lg bg-[#ff5500] px-5 py-3 text-sm font-bold text-white hover:bg-orange-600" to={`/checkout/complete/${payment.rentalId}`}>Xem đơn thuê</Link>}
          <Link className="rounded-lg border border-gray-200 px-5 py-3 text-sm font-bold text-gray-700 hover:bg-gray-50" to={failed || error ? '/cart' : '/'}> {failed || error ? 'Quay lại giỏ hàng' : 'Về trang chủ'}</Link>
        </div>
      </section>
    </main>
  )
}
