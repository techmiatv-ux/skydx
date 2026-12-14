// Client for POST /api/v1/me/personal-workspace (P0-01A).

const ENDPOINT = '/api/v1/me/personal-workspace'
const PENDING_KEY = 'skydx.onboarding.idempotencyKey'

// One message per error code of the API contract (P0-01A section 8.2).
const MESSAGES = {
  UNAUTHENTICATED: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
  ACCESS_DENIED: 'Bạn không có quyền thực hiện thao tác này.',
  ACCOUNT_TYPE_NOT_ALLOWED: 'Chỉ tài khoản cá nhân mới có không gian làm việc cá nhân.',
  SUBSCRIPTION_NOT_ACTIVE: 'Gói dịch vụ của bạn chưa hoạt động hoặc đã hết hạn. Vui lòng kích hoạt hoặc gia hạn gói rồi thử lại.',
  USER_NOT_ACTIVE: 'Tài khoản của bạn đang bị tạm khóa hoặc đã đóng. Vui lòng liên hệ bộ phận hỗ trợ.',
  PROVISIONING_CONFLICT: 'Không gian cá nhân của bạn hiện không dùng được (ví dụ: đang bị tạm ngưng). Vui lòng liên hệ bộ phận hỗ trợ.',
  IDEMPOTENCY_KEY_REQUIRED: 'Yêu cầu không hợp lệ. Vui lòng tải lại trang rồi thử lại.',
  IDEMPOTENCY_KEY_INVALID: 'Yêu cầu không hợp lệ. Vui lòng tải lại trang rồi thử lại.',
  INTERNAL_ERROR: 'Hệ thống đang gặp sự cố. Vui lòng thử lại sau ít phút.',
}
const NETWORK_MESSAGE = 'Không kết nối được máy chủ. Vui lòng kiểm tra mạng rồi thử lại.'
const UNEXPECTED_MESSAGE = 'Đã xảy ra lỗi không mong muốn. Vui lòng thử lại sau.'

// Kept in memory too, for browsers where sessionStorage is unavailable.
let pendingKeyInMemory = null

/**
 * Asks the server to provision the caller's personal workspace.
 *
 * The Idempotency-Key is kept until the outcome is known, so a retry after a network error or
 * a 5xx reuses it and cannot create a second workspace. Resolves to
 * { ok: true, created, workspace, correlationId } or
 * { ok: false, retryable, code, message, correlationId }; it never rejects.
 */
export async function provisionPersonalWorkspace(accessToken) {
  const idempotencyKey = pendingIdempotencyKey()
  let response
  try {
    response = await fetch(ENDPOINT, {
      method: 'POST',
      headers: { Authorization: `Bearer ${accessToken}`, 'Idempotency-Key': idempotencyKey },
    })
  } catch {
    return { ok: false, retryable: true, code: null, message: NETWORK_MESSAGE, correlationId: null }
  }

  const body = await response.json().catch(() => null)
  const correlationId = body?.meta?.correlationId ?? body?.error?.correlationId
    ?? response.headers.get('X-Correlation-Id')

  if (response.ok && body?.data) {
    clearPendingIdempotencyKey()
    // 201 is a creation, or the replayed answer to an earlier creation with this key.
    return { ok: true, created: response.status === 201, workspace: body.data, correlationId }
  }

  const retryable = response.ok || response.status >= 500 || response.status === 408 || response.status === 429
  if (!retryable) {
    // A definite refusal: the server kept nothing for this key, so the next attempt gets a new one.
    clearPendingIdempotencyKey()
  }
  const code = body?.error?.code ?? null
  return {
    ok: false,
    retryable,
    code,
    message: MESSAGES[code] ?? (retryable ? MESSAGES.INTERNAL_ERROR : UNEXPECTED_MESSAGE),
    correlationId,
  }
}

function pendingIdempotencyKey() {
  const key = readSession(PENDING_KEY) ?? pendingKeyInMemory ?? newUuid()
  pendingKeyInMemory = key
  writeSession(PENDING_KEY, key)
  return key
}

function clearPendingIdempotencyKey() {
  pendingKeyInMemory = null
  writeSession(PENDING_KEY, null)
}

export function readSession(key) {
  try {
    return window.sessionStorage.getItem(key)
  } catch {
    return null
  }
}

export function writeSession(key, value) {
  try {
    if (value == null) window.sessionStorage.removeItem(key)
    else window.sessionStorage.setItem(key, value)
  } catch {
    // Storage disabled: the value then lives only as long as this page.
  }
}

/** A random (version 4) UUID; crypto.randomUUID exists only on HTTPS and localhost. */
function newUuid() {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
