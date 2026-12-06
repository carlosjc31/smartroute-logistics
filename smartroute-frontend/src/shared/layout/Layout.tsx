import { NavLink, Outlet } from 'react-router'
import { UserMenu } from '../auth/UserMenu'
import { TenantUnavailable } from '../auth/TenantUnavailable'
import { useTenantUnavailable } from '../auth/useTenantUnavailable'

export function Layout() {
  const tenantUnavailable = useTenantUnavailable()
  return (
    <div className="app">
      <header className="topbar">
        <span className="brand">SmartRoute Dispatcher</span>
        <nav>
          <NavLink to="/" end>Novo despacho</NavLink>
          <NavLink to="/trips">Viagens</NavLink>
        </nav>
        <UserMenu />
      </header>
      <main className="content">
        {tenantUnavailable ? <TenantUnavailable /> : <Outlet />}
      </main>
    </div>
  )
}
