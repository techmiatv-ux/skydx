import { useState } from 'react'
import './App.css'
import './PersonalWorkspaceOnboarding.css'
import Topbar from './Topbar.jsx'
import { provisionPersonalWorkspace, readSession, writeSession } from './onboardingApi.js'

// Sign-in (EPIC-200) does not exist yet. Until it does, development builds let you paste an
// access token from scripts/dev-token.sh; production builds have no token source at all.
const DEV_TOKEN_KEY = 'skydx.dev.accessToken'

const labels = {
  PERSONAL: 'Cá nhân',
  WORKSPACE_OWNER: 'Chủ sở hữu',
  ACTIVE: 'Đang hoạt động',
  INDIVIDUAL_PILOT: 'Cá nhân (thí điểm)',
}
const dateTime = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'medium', timeStyle: 'short' })

function PersonalWorkspaceOnboarding() {
  const [devToken, setDevToken] = useState(() => (import.meta.env.DEV ? readSession(DEV_TOKEN_KEY) ?? '' : ''))
  const [state, setState] = useState({ status: 'idle' })
  const accessToken = devToken.trim()

  function changeDevToken(value) {
    setDevToken(value)
    writeSession(DEV_TOKEN_KEY, value.trim() || null)
  }

  async function provision() {
    setState({ status: 'loading' })
    const result = await provisionPersonalWorkspace(accessToken)
    setState(result.ok ? { status: 'success', ...result } : { status: 'error', ...result })
  }

  const loading = state.status === 'loading'

  return <main className="app-shell">
    <Topbar current="onboarding" />
    <section className="onboarding">
      <p className="eyebrow">BẮT ĐẦU</p>
      <h1>Không gian làm việc cá nhân</h1>
      <p className="onboarding-lead">Chúng tôi tạo cho bạn một không gian làm việc riêng, kích hoạt gói dịch vụ cá nhân và đặt bạn làm chủ sở hữu. Bạn chỉ cần làm việc này một lần.</p>

      {import.meta.env.DEV && <DevTokenBox value={devToken} onChange={changeDevToken} />}

      {state.status === 'success'
        ? <WorkspaceSummary result={state} />
        : <div className="onboarding-card">
          {state.status === 'error' && <div className="alert" role="alert">
            <p>{state.message}</p>
            {state.correlationId && <p className="reference">Mã tham chiếu: <code>{state.correlationId}</code></p>}
          </div>}
          {!accessToken && <p className="onboarding-note">Vui lòng đăng nhập để tiếp tục.</p>}
          <div className="onboarding-actions">
            <button className="primary" type="button" onClick={provision} disabled={loading || !accessToken} aria-busy={loading}>
              {loading ? 'Đang tạo…' : state.status === 'error' && state.retryable ? 'Thử lại' : 'Tạo không gian cá nhân'}
            </button>
          </div>
        </div>}
    </section>
  </main>
}

function WorkspaceSummary({ result }) {
  const { workspace, created, correlationId } = result
  return <div className="onboarding-card" role="status">
    <h2>{created ? 'Không gian cá nhân đã sẵn sàng' : 'Bạn đã có không gian cá nhân'}</h2>
    <dl className="workspace-details">
      <dt>Tên</dt><dd>{workspace.workspaceName}</dd>
      <dt>Loại</dt><dd>{labels[workspace.workspaceType] ?? workspace.workspaceType}</dd>
      <dt>Vai trò của bạn</dt><dd>{labels[workspace.role] ?? workspace.role}</dd>
      <dt>Gói dịch vụ</dt>
      <dd>
        {labels[workspace.planCode] ?? workspace.planCode} · {labels[workspace.subscriptionStatus] ?? workspace.subscriptionStatus}
        {' · '}{workspace.subscriptionEndsAt ? `đến ${dateTime.format(new Date(workspace.subscriptionEndsAt))}` : 'không thời hạn'}
      </dd>
      <dt>Ngày tạo</dt><dd>{dateTime.format(new Date(workspace.createdAt))}</dd>
    </dl>
    {correlationId && <p className="reference">Mã tham chiếu: <code>{correlationId}</code></p>}
    <div className="onboarding-actions"><a className="button-link" href="#/">Đến trang tin đăng</a></div>
  </div>
}

function DevTokenBox({ value, onChange }) {
  return <details className="dev-token" open={!value}>
    <summary>Mã truy cập (chỉ môi trường phát triển)</summary>
    <p>Chưa có chức năng đăng nhập. Tạo mã bằng <code>scripts/dev-token.sh</code> rồi dán vào đây. Mã chỉ được lưu trong phiên trình duyệt này.</p>
    <label>Access token
      <textarea rows="3" value={value} onChange={e => onChange(e.target.value)} spellCheck="false" autoComplete="off" placeholder="eyJhbGciOiJIUzI1NiIs…" />
    </label>
  </details>
}

export default PersonalWorkspaceOnboarding
