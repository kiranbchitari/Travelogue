import { useCallback, useState, type ReactNode } from 'react'
import { GoogleButton } from '../lib/auth'
import './landing.css'

const PLAY = 'https://play.google.com/store/apps/details?id=com.travelogue.app'
const PRIVACY = 'https://kiranbchitari.github.io/Travelogue/privacy.html'
const SITE = 'https://kiranbchitari.github.io/Travelogue/'
const CONTACT = 'mailto:kiranbchitari@gmail.com'

/** What people see before they sign in: the product, and the way in. */
export default function LandingPage() {
  const [error, setError] = useState('')
  const onError = useCallback((m: string) => setError(m), [])

  return (
    <div className="lp">
      <Nav onError={onError} />

      <header className="lp-hero" id="top">
        <div className="lp-wrap lp-hero-grid">
          <div className="lp-hero-copy">
            <span className="lp-eyebrow"><span className="lp-dot" /> Now on the web, in sync with your phone</span>
            <h1>Every journey,<br /><em>kept beautifully.</em></h1>
            <p className="lp-lede">
              A travel diary, day-by-day planner and trip expense tracker in one private place. Type out the
              itinerary, bookings and expenses on your laptop — they're on your phone before you close the lid.
            </p>
            <div className="lp-cta">
              <GoogleButton onError={onError} width={250} />
              <a className="lp-play" href={PLAY} target="_blank" rel="noreferrer"><PlayIcon /> Get the Android app</a>
            </div>
            {error && <div className="lp-error">{error}</div>}
            <ul className="lp-trust">
              <li>✓ Free</li>
              <li>✓ No ads or tracking</li>
              <li>✓ Plan together</li>
              <li>✓ Same account as the app</li>
            </ul>
          </div>
          <div className="lp-hero-art">
            <img src="/img/hero.webp" width={1600} height={1037} alt="Travelogue on two phones: the home screen with an upcoming Kyoto trip, and the Kerala Backwaters trip overview with 75% of the budget spent." />
          </div>
        </div>
        <Hills />
      </header>

      <section className="lp-strip">
        <div className="lp-wrap lp-strip-grid">
          <Stat big="10" label="trip sections, from itinerary to diary" />
          <Stat big="3" label="roles: owner, can edit, view only" />
          <Stat big="Any" label="currency, at rates you choose" />
          <Stat big="Live" label="sync between laptop and phone" />
        </div>
      </section>

      <section className="lp-section" id="how">
        <div className="lp-wrap">
          <SectionHead kicker="Phone + laptop" title="Plan at your desk. Travel with your phone.">
            Long lists, booking references and the day's expenses are quicker with a keyboard. Travelogue on the
            web is the same app, the same trips, the same account.
          </SectionHead>
          <div className="lp-steps">
            <Step n="1" title="Sign in with Google">Use the Google account you use in the Travelogue app. Your trips are already here.</Step>
            <Step n="2" title="Fill in the details">Itinerary, stays, tickets, places, expenses and diary entries — with a full keyboard and a big screen.</Step>
            <Step n="3" title="Pick up your phone">Everything you added is there, offline too. Changes on the phone show up here just as fast.</Step>
          </div>
          <BrowserMock />
        </div>
      </section>

      <section className="lp-section lp-tint" id="features">
        <div className="lp-wrap">
          <SectionHead kicker="Features" title="Your whole trip, in one place.">
            Plan it before you go, track it while you're there, and keep it once you're home.
          </SectionHead>

          <Feature img="/img/itinerary.webp" kicker="Plan" title="Plan each day, hour by hour." alt="The itinerary for Kerala Backwaters, with timed activities ticked off.">
            <li>A day for every date, filled in as soon as you create the trip</li>
            <li>Times, places, costs and notes for every activity</li>
            <li>Stays, bookings, places and useful contacts kept with each trip</li>
          </Feature>
          <Feature img="/img/expenses.webp" kicker="Spend" title="Split costs, settle up." alt="The financial summary with balances and who owes whom." flip>
            <li>Log expenses in any currency, converted at rates you enter</li>
            <li>Split equally or by exact amounts between travellers</li>
            <li>A clear who-owes-whom, and payments recorded with one click</li>
          </Feature>
          <Feature img="/img/memories.webp" kicker="Remember" title="Photos and stories from every trip." alt="The memories scrapbook and a day-by-day trip story." wide>
            <li>A diary with moods, tags and photos for each day</li>
            <li>Upload a whole folder of photos at once — shrunk before upload</li>
            <li>Relive it as a story on your phone</li>
          </Feature>

          <div className="lp-cards">
            <Card icon="🏨" title="Stays">Check-in dates, prices, amenities and your own review with ratings.</Card>
            <Card icon="🎫" title="Bookings">Flights, trains, buses and ferries, with tickets and PDFs attached.</Card>
            <Card icon="📍" title="Places">Beaches, cafés and forts — mapped on your phone from the address or a Maps link.</Card>
            <Card icon="📇" title="Contacts">Drivers, guides and hotel desks, one tap from a call or WhatsApp.</Card>
            <Card icon="💱" title="Currencies">Totals in the trip currency. Nothing is guessed: amounts without a rate are shown apart.</Card>
            <Card icon="🗂️" title="Trip documents">Visas, insurance and passports kept with the trip.</Card>
          </div>
        </div>
      </section>

      <section className="lp-section" id="together">
        <div className="lp-wrap lp-split">
          <div>
            <SectionHead kicker="Together" title="One trip, everyone on it." left>
              Invite your travel companions by email or with a link. Everyone sees the same plan and the same
              expenses, and each change shows who made it.
            </SectionHead>
            <div className="lp-roles">
              <Role name="Owner" desc="Invites people, sets roles, and is the only one who can delete the trip." />
              <Role name="Can edit" desc="Adds and changes everything: days, stays, expenses, photos." />
              <Role name="View only" desc="Sees the whole trip and changes nothing. Perfect for family back home." />
            </div>
          </div>
          <div className="lp-art-card">
            <img src="/img/holidays.webp" width={800} height={1037} loading="lazy" alt="The holiday planner, with days off for Asha, Rohan and Dev." />
            <span className="lp-art-badge">Holiday planner · in the app</span>
          </div>
        </div>
      </section>

      <section className="lp-privacy" id="privacy">
        <div className="lp-wrap lp-privacy-grid">
          <div>
            <span className="lp-kicker light">Privacy</span>
            <h2>Your data stays yours.</h2>
            <p>
              No ads, no analytics and no tracking. Your trips are saved in your account and on your phone, so they
              come back on a new phone and reach only the people you invite. Every table is guarded by row-level
              security, on the web exactly as in the app.
            </p>
            <a className="lp-link-light" href={PRIVACY} target="_blank" rel="noreferrer">Read the Privacy Policy →</a>
          </div>
          <ul className="lp-checks">
            <li><strong>Private photo storage.</strong> Trip photos and tickets are readable only by people on the trip.</li>
            <li><strong>Backups to your own Drive.</strong> Optional, from the app, into a folder only Travelogue can see.</li>
            <li><strong>Leave any time.</strong> Delete a trip, leave a shared one, or delete your account from the app.</li>
          </ul>
        </div>
      </section>

      <section className="lp-section" id="faq">
        <div className="lp-wrap lp-narrow">
          <SectionHead kicker="Questions" title="Good to know." />
          <Faq q="Do I need the Android app?">
            No — you can plan a whole trip here. The app adds offline access, Trip mode with check-ins, the route
            map, trip stories, the holiday planner and Drive backups.
          </Faq>
          <Faq q="How does it stay in sync with my phone?">
            Both use the same account. Changes made here reach an open phone within seconds and a closed one the
            next time it syncs. Edits on the phone appear here just as quickly.
          </Faq>
          <Faq q="Can my friends use it without the app?">
            Yes. Invite them by email or share a link; they sign in with Google here or in the app and join the trip.
          </Faq>
          <Faq q="Does it look up exchange rates?">
            No. You enter the rates you actually got. Amounts in a currency without a rate are listed separately
            instead of being silently wrong.
          </Faq>
          <Faq q="What does it cost?">Nothing. There are no ads and no paid tiers.</Faq>
        </div>
      </section>

      <section className="lp-final">
        <div className="lp-wrap lp-final-inner">
          <h2>Your next trip starts here.</h2>
          <p>Sign in with the Google account you use in Travelogue.</p>
          <GoogleButton onError={onError} />
        </div>
        <Hills />
      </section>

      <footer className="lp-footer">
        <div className="lp-wrap lp-footer-grid">
          <div>
            <a className="lp-brand" href="#top"><img src="/icon-180.png" alt="" /> Travelogue</a>
            <p className="lp-muted">Every journey, kept beautifully.</p>
          </div>
          <FooterCol title="Product">
            <a href="#features">Features</a>
            <a href="#together">Plan together</a>
            <a href="#faq">FAQ</a>
          </FooterCol>
          <FooterCol title="Get the app">
            <a href={PLAY} target="_blank" rel="noreferrer">Google Play</a>
            <a href={SITE} target="_blank" rel="noreferrer">About Travelogue</a>
          </FooterCol>
          <FooterCol title="Legal & help">
            <a href={PRIVACY} target="_blank" rel="noreferrer">Privacy Policy</a>
            <a href={CONTACT}>Contact</a>
          </FooterCol>
        </div>
        <div className="lp-wrap lp-footer-base">
          <span>© {new Date().getFullYear()} Kiran B Chitari</span>
          <span>Screenshots show the app's sample trips. Photos: Wikimedia Commons contributors (CC BY / CC BY-SA).</span>
        </div>
      </footer>
    </div>
  )
}

function Nav({ onError }: { onError: (m: string) => void }) {
  const [open, setOpen] = useState(false)
  return (
    <nav className="lp-nav">
      <div className="lp-wrap lp-nav-inner">
        <a className="lp-brand" href="#top"><img src="/icon-180.png" alt="" /> Travelogue</a>
        <div className={`lp-nav-links ${open ? 'open' : ''}`} onClick={() => setOpen(false)}>
          <a href="#how">How it works</a>
          <a href="#features">Features</a>
          <a href="#together">Together</a>
          <a href="#privacy">Privacy</a>
          <a href="#faq">FAQ</a>
        </div>
        <div className="lp-nav-actions">
          <a className="lp-btn lp-btn-ghost lp-hide-s" href={PLAY} target="_blank" rel="noreferrer">Get the app</a>
          <GoogleButton onError={onError} compact />
          <button className="lp-burger" aria-label="Menu" onClick={() => setOpen(!open)}>☰</button>
        </div>
      </div>
    </nav>
  )
}

function SectionHead({ kicker, title, children, left }: { kicker: string; title: string; children?: ReactNode; left?: boolean }) {
  return (
    <div className={`lp-head ${left ? 'left' : ''}`}>
      <span className="lp-kicker">{kicker}</span>
      <h2>{title}</h2>
      {children && <p>{children}</p>}
    </div>
  )
}

function Stat({ big, label }: { big: string; label: string }) {
  return <div className="lp-stat"><strong>{big}</strong><span>{label}</span></div>
}

function Step({ n, title, children }: { n: string; title: string; children: ReactNode }) {
  return (
    <div className="lp-step">
      <span className="lp-step-n">{n}</span>
      <h3>{title}</h3>
      <p>{children}</p>
    </div>
  )
}

function Feature({ img, alt, kicker, title, children, flip, wide }: {
  img: string; alt: string; kicker: string; title: string; children: ReactNode; flip?: boolean; wide?: boolean
}) {
  return (
    <div className={`lp-feature ${flip ? 'flip' : ''} ${wide ? 'wide' : ''}`}>
      <div className="lp-art-card">
        <img src={img} alt={alt} loading="lazy" width={wide ? 1600 : 800} height={1037} />
      </div>
      <div className="lp-feature-copy">
        <span className="lp-kicker">{kicker}</span>
        <h3>{title}</h3>
        <ul>{children}</ul>
      </div>
    </div>
  )
}

function Card({ icon, title, children }: { icon: string; title: string; children: ReactNode }) {
  return (
    <div className="lp-card">
      <span className="lp-card-icon">{icon}</span>
      <h4>{title}</h4>
      <p>{children}</p>
    </div>
  )
}

function Role({ name, desc }: { name: string; desc: string }) {
  return <div className="lp-role"><strong>{name}</strong><span>{desc}</span></div>
}

function Faq({ q, children }: { q: string; children: ReactNode }) {
  return (
    <details className="lp-faq">
      <summary>{q}</summary>
      <p>{children}</p>
    </details>
  )
}

function FooterCol({ title, children }: { title: string; children: ReactNode }) {
  return <div className="lp-footer-col"><h5>{title}</h5>{children}</div>
}

/** A browser window showing the web app's expenses screen, drawn in HTML so it stays crisp. */
function BrowserMock() {
  const rows: [string, string, string, string][] = [
    ['🍲', 'Fish thali dinner', 'Food · Paid by Asha · split 3 ways', '₹1,800'],
    ['🚕', 'Airport cab', 'Transportation · Paid by Dev', '₹1,250'],
    ['🎟️', 'Spice farm tour', 'Activities · Paid by Nikhil · split 3 ways', '₹2,400'],
    ['🏨', 'Sea Breeze Homestay', 'Hotel · Paid by Asha', '₹15,000'],
  ]
  return (
    <div className="lp-browser" aria-hidden>
      <div className="lp-browser-bar">
        <span className="lp-dots"><i /><i /><i /></span>
        <span className="lp-url">travelogue · Goa with friends · Expenses</span>
      </div>
      <div className="lp-browser-body">
        <div className="lp-mock-tabs">
          {['Overview', 'Itinerary', 'Expenses', 'Stays', 'Bookings', 'Places', 'Diary', 'Photos'].map((t) => (
            <span key={t} className={t === 'Expenses' ? 'on' : ''}>{t}</span>
          ))}
        </div>
        <div className="lp-mock-grid">
          <div>
            <div className="lp-mock-stats">
              <span><small>Spent</small>₹20,450</span>
              <span><small>Budget</small>₹40,000</span>
              <span><small>Left</small>₹19,550</span>
            </div>
            <div className="lp-mock-bar"><i style={{ width: '51%' }} /></div>
            {rows.map(([e, t, s, a]) => (
              <div key={t} className="lp-mock-row">
                <span className="lp-mock-emoji">{e}</span>
                <span className="lp-mock-text"><b>{t}</b><small>{s}</small></span>
                <b>{a}</b>
              </div>
            ))}
          </div>
          <div className="lp-mock-side">
            <b className="lp-mock-h">Balances</b>
            <div><span>Asha</span><em className="pos">gets back ₹5,584</em></div>
            <div><span>Nikhil</span><em className="pos">gets back ₹4,505</em></div>
            <div><span>Dev</span><em className="neg">owes ₹10,089</em></div>
            <b className="lp-mock-h">To settle up</b>
            <div><span>Dev → Asha ₹5,584</span><em className="lp-mock-link">Record</em></div>
            <div><span>Dev → Nikhil ₹4,505</span><em className="lp-mock-link">Record</em></div>
          </div>
        </div>
      </div>
      <div className="lp-phone-peek">
        <img src="/img/expenses.webp" alt="" loading="lazy" />
      </div>
    </div>
  )
}

function Hills() {
  return (
    <svg className="lp-hills" viewBox="0 0 1440 160" preserveAspectRatio="none" aria-hidden>
      <path d="M0 90 C 240 30 420 120 720 70 S 1200 20 1440 80 L1440 160 L0 160 Z" fill="#e8a27f" opacity=".55" />
      <path d="M0 120 C 300 70 520 150 820 105 S 1260 80 1440 115 L1440 160 L0 160 Z" fill="#8fb79c" opacity=".7" />
      <path d="M0 145 C 360 115 700 165 1040 135 S 1320 128 1440 140 L1440 160 L0 160 Z" fill="#2f5a4c" />
    </svg>
  )
}

function PlayIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden>
      <path d="M4 2.8v18.4c0 .7.8 1.1 1.4.7l15.2-9.2c.6-.4.6-1.2 0-1.6L5.4 2.1C4.8 1.7 4 2.1 4 2.8z" fill="currentColor" />
    </svg>
  )
}
