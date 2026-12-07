import { useEffect } from 'react'
import { Link, NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { Icon } from './components/Icon'
import { Avatar, Spinner } from './components/ui'
import { useUnreadCount } from './lib/activity'
import { useAuth, useMe } from './lib/auth'
import { useLiveUpdates, useTrips } from './lib/db'
import { useBrightness, useTripMode } from './lib/prefs'
import ExpensesPage from './pages/ExpensesPage'
import HolidaysPage from './pages/HolidaysPage'
import HomePage from './pages/HomePage'
import JoinPage from './pages/JoinPage'
import LandingPage from './pages/LandingPage'
import MemoriesPage from './pages/MemoriesPage'
import NotificationsPage from './pages/NotificationsPage'
import SettingsPage from './pages/SettingsPage'
import CategoriesPage from './pages/settings/CategoriesPage'
import ProfilePage from './pages/settings/ProfilePage'
import RatesPage from './pages/settings/RatesPage'
import TravellersPage from './pages/settings/TravellersPage'
import TripPage from './pages/TripPage'
import TripsPage from './pages/TripsPage'

/** The phone's bottom bar, in its order. */
const TABS = [
  { to: '/', label: 'Home', icon: 'home', end: true },
  { to: '/trips', label: 'Trips', icon: 'trips' },
  { to: '/expenses', label: 'Expenses', icon: 'wallet' },
  { to: '/memories', label: 'Memories', icon: 'memories' },
  { to: '/settings', label: 'Settings', icon: 'settings' },
]

export default function App() {
  const { session, loading } = useAuth()
  const location = useLocation()
  useLiveUpdates(!!session)
  useBrightnessOnPage(!!session)

  if (loading) return <Spinner label="Opening Travelogue…" />
  if (!session) {
    // Keep a join link through sign-in.
    if (location.pathname.startsWith('/join/')) sessionStorage.setItem('after-sign-in', location.pathname)
    return <LandingPage />
  }
  const after = sessionStorage.getItem('after-sign-in')
  if (after) {
    sessionStorage.removeItem('after-sign-in')
    return <Navigate to={after} replace />
  }

  return (
    <div className="shell">
      <Sidebar />
      <PhoneTopBar />
      <main className="main">
        <Routes>
          <Route path="/" element={<HomeOrTripMode />} />
          <Route path="/trips" element={<TripsPage />} />
          <Route path="/trips/:tripId/*" element={<TripPage />} />
          <Route path="/expenses" element={<ExpensesPage />} />
          <Route path="/memories" element={<MemoriesPage />} />
          <Route path="/holidays" element={<HolidaysPage />} />
          <Route path="/notifications" element={<NotificationsPage />} />
          <Route path="/settings" element={<SettingsPage />} />
          <Route path="/settings/profile" element={<ProfilePage />} />
          <Route path="/settings/travellers" element={<TravellersPage />} />
          <Route path="/settings/categories" element={<CategoriesPage />} />
          <Route path="/settings/rates" element={<RatesPage />} />
          <Route path="/join/:code" element={<JoinPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
      <BottomBar />
    </div>
  )
}

/** With Trip mode on, Home is that trip's day page, as on the phone. */
function HomeOrTripMode() {
  const [modeTrip, setModeTrip] = useTripMode()
  const trips = useTrips()
  const exists = !!modeTrip && !!trips.data?.some((t) => t.id === modeTrip)
  // The trip is gone (deleted, or I left it): Trip mode turns off.
  useEffect(() => {
    if (modeTrip && trips.isSuccess && !exists) setModeTrip(null)
  }, [modeTrip, trips.isSuccess, exists, setModeTrip])
  if (exists) return <Navigate to={`/trips/${modeTrip}/today`} replace />
  return <HomePage />
}

function useBrightnessOnPage(signedIn: boolean) {
  const [mode] = useBrightness()
  useEffect(() => {
    const root = document.documentElement
    if (!signedIn || mode === 'SYSTEM') delete root.dataset.theme
    else root.dataset.theme = mode === 'DARK' ? 'dark' : 'light'
  }, [mode, signedIn])
}

function Badge({ n }: { n: number }) {
  if (n <= 0) return null
  return <span className="badge">{n > 99 ? '99+' : n}</span>
}

function Sidebar() {
  const me = useMe()
  const unread = useUnreadCount()
  return (
    <aside className="sidebar">
      <Link to="/" className="brand">
        <img src="/icon-180.png" alt="" />
        <span>Travelogue</span>
      </Link>
      <Link to="/trips?new=1" className="btn btn-primary sidebar-new"><Icon name="plus" size={18} /> New trip</Link>
      <nav className="side-nav">
        {TABS.slice(0, 4).map((t) => (
          <NavLink key={t.to} to={t.to} end={t.end}><Icon name={t.icon} /> {t.label}</NavLink>
        ))}
        <NavLink to="/holidays"><Icon name="calendar" /> Holiday planner</NavLink>
        <NavLink to="/notifications"><Icon name="bell" /> Notifications <Badge n={unread} /></NavLink>
        <NavLink to="/settings"><Icon name="settings" /> Settings</NavLink>
      </nav>
      <Link to="/settings/profile" className="side-me">
        <Avatar name={me.name} src={me.avatar} size={34} />
        <span className="grow">
          <strong className="ellipsis">{me.name}</strong>
          <span className="small muted ellipsis">{me.email}</span>
        </span>
      </Link>
    </aside>
  )
}

function PhoneTopBar() {
  const me = useMe()
  const unread = useUnreadCount()
  return (
    <header className="phone-top">
      <Link to="/" className="brand">
        <img src="/icon-180.png" alt="" />
        <span>Travelogue</span>
      </Link>
      <span className="grow" />
      <NavLink to="/holidays" className="phone-icon" aria-label="Holiday planner"><Icon name="calendar" /></NavLink>
      <NavLink to="/notifications" className="phone-icon" aria-label={unread ? `Notifications, ${unread} new` : 'Notifications'}>
        <Icon name="bell" />
        <Badge n={unread} />
      </NavLink>
      <Link to="/settings/profile" aria-label="Profile"><Avatar name={me.name} src={me.avatar} size={30} /></Link>
    </header>
  )
}

function BottomBar() {
  const [modeTrip] = useTripMode()
  const { pathname } = useLocation()
  // Trip mode hides the bar on its page, like the phone.
  if (modeTrip && pathname === `/trips/${modeTrip}/today`) return null
  return (
    <nav className="bottom-bar">
      {TABS.map((t) => (
        <NavLink key={t.to} to={t.to} end={t.end}>
          <Icon name={t.icon} />
          <span>{t.label}</span>
        </NavLink>
      ))}
    </nav>
  )
}
