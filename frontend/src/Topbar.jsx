const links = [
  { id: 'properties', href: '#/', label: 'Tin đăng' },
  { id: 'onboarding', href: '#/onboarding', label: 'Không gian cá nhân' },
]

function Topbar({ current }) {
  return <header className="topbar">
    <a className="brand" href="#/">sky<span>dx</span></a>
    <nav className="top-nav" aria-label="Điều hướng chính">
      {links.map(link => <a key={link.id} href={link.href} aria-current={link.id === current ? 'page' : undefined}>{link.label}</a>)}
    </nav>
  </header>
}

export default Topbar
