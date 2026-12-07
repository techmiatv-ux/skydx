import { useEffect, useState } from 'react'
import './App.css'

const emptyForm = { name: '', propertyType: 'Căn hộ', address: '', price: '', bedrooms: 1, description: '' }
const money = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 })

function App() {
  const [properties, setProperties] = useState([])
  const [form, setForm] = useState(emptyForm)
  const [editingId, setEditingId] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  async function loadProperties() {
    setLoading(true)
    try {
      const response = await fetch('/api/properties')
      if (!response.ok) throw new Error('Không tải được danh sách bất động sản.')
      setProperties(await response.json())
      setError('')
    } catch (err) { setError(err.message) } finally { setLoading(false) }
  }

  useEffect(() => { loadProperties() }, [])

  async function submit(event) {
    event.preventDefault()
    setError('')
    const payload = { ...form, price: Number(form.price), bedrooms: Number(form.bedrooms) }
    try {
      const response = await fetch(editingId ? `/api/properties/${editingId}` : '/api/properties', {
        method: editingId ? 'PUT' : 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload),
      })
      if (!response.ok) throw new Error('Không lưu được. Vui lòng kiểm tra thông tin và thử lại.')
      setForm(emptyForm); setEditingId(null); await loadProperties()
    } catch (err) { setError(err.message) }
  }

  function edit(property) {
    setEditingId(property.id)
    setForm({ name: property.name, propertyType: property.propertyType, address: property.address,
      price: property.price, bedrooms: property.bedrooms, description: property.description })
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  async function remove(id) {
    if (!window.confirm('Xóa tin đăng này?')) return
    const response = await fetch(`/api/properties/${id}`, { method: 'DELETE' })
    if (response.ok) await loadProperties()
    else setError('Không xóa được tin đăng.')
  }

  return <main className="app-shell">
    <header className="topbar"><a className="brand" href="/">sky<span>dx</span></a><span className="top-note">Quản lý bất động sản</span></header>
    <section className="intro"><p className="eyebrow">KHÔNG GIAN CỦA BẠN</p><h1>Tin đăng bất động sản</h1><p>Quản lý danh sách nhà và căn hộ của bạn tại một nơi.</p></section>
    {error && <div className="alert" role="alert">{error}</div>}
    <section className="workspace">
      <form className="property-form" onSubmit={submit}>
        <h2>{editingId ? 'Cập nhật tin đăng' : 'Thêm tin đăng'}</h2>
        <label>Tên bất động sản<input required maxLength="200" value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} placeholder="Ví dụ: Căn hộ 2 phòng ngủ" /></label>
        <div className="form-row"><label>Loại hình<select value={form.propertyType} onChange={e => setForm({ ...form, propertyType: e.target.value })}><option>Căn hộ</option><option>Nhà phố</option><option>Biệt thự</option><option>Đất nền</option></select></label><label>Số phòng ngủ<input type="number" min="0" value={form.bedrooms} onChange={e => setForm({ ...form, bedrooms: e.target.value })} /></label></div>
        <label>Địa chỉ<input required maxLength="500" value={form.address} onChange={e => setForm({ ...form, address: e.target.value })} placeholder="Quận, thành phố" /></label>
        <label>Giá (VND)<input required type="number" min="0" value={form.price} onChange={e => setForm({ ...form, price: e.target.value })} placeholder="0" /></label>
        <label>Mô tả<textarea maxLength="10000" rows="3" value={form.description} onChange={e => setForm({ ...form, description: e.target.value })} /></label>
        <div className="form-actions"><button className="primary" type="submit">{editingId ? 'Lưu thay đổi' : 'Đăng tin'}</button>{editingId && <button type="button" onClick={() => { setEditingId(null); setForm(emptyForm) }}>Hủy</button>}</div>
      </form>
      <section className="listing"><div className="listing-heading"><div><p className="eyebrow">DANH SÁCH</p><h2>Bất động sản của bạn</h2></div><span className="count">{properties.length} tin</span></div>
        {loading ? <p className="empty">Đang tải dữ liệu…</p> : properties.length === 0 ? <p className="empty">Chưa có tin đăng. Hãy thêm bất động sản đầu tiên.</p> : <div className="cards">{properties.map(p => <article className="property-card" key={p.id}><div className="card-top"><span className="tag">{p.propertyType}</span><span className="bedrooms">{p.bedrooms} phòng ngủ</span></div><h3>{p.name}</h3><p className="address">{p.address}</p><p className="price">{money.format(p.price)}</p>{p.description && <p className="description">{p.description}</p>}<div className="card-actions"><button onClick={() => edit(p)}>Chỉnh sửa</button><button className="delete" onClick={() => remove(p.id)}>Xóa</button></div></article>)}</div>}
      </section>
    </section>
  </main>
}

export default App
