import { describe, expect, it } from 'vitest'
import { balances, Converter, equalShares, HomeConverter, suggestTransfers, tripFinance, withPairRate } from './finance'
import type { Expense, ExpenseSplit } from './types'

const exp = (p: Partial<Expense>) => ({ id: 'x', trip_id: 't', amount: 0, currency: 'INR', split_type: 'NONE', paid_by_traveller_id: null, category_icon: null, category_name: null, category_color: null, date: '2026-01-01', ...p }) as Expense

describe('finance', () => {
  it('splits equally with the remainder cent first', () => {
    expect([...equalShares(100, ['a', 'b', 'c']).values()]).toEqual([33.34, 33.33, 33.33])
  })
  it('balances and settles a shared dinner', () => {
    const e = { id: 'e', amount: 90, currency: 'INR', split_type: 'EQUAL', paid_by_traveller_id: 'a' } as Expense
    const splits = [...equalShares(90, ['a', 'b', 'c'])].map(([t, amount]) => ({ expense_id: 'e', traveller_id: t, amount }) as ExpenseSplit)
    const b = balances(['a', 'b', 'c'], [e], splits, [], new Converter('INR', []))
    expect(b.find((x) => x.travellerId === 'a')!.net).toBe(60)
    expect(suggestTransfers(b)).toEqual([
      { from: 'b', to: 'a', amount: 30 },
      { from: 'c', to: 'a', amount: 30 },
    ])
  })
  it('converts into the home currency in the phone order', () => {
    const trips = [{ id: 'eu', currency: 'EUR' }, { id: 'th', currency: 'THB' }]
    const tripRates = [{ trip_id: 'eu', currency: 'CHF', rate: 1.05 }, { trip_id: 'th', currency: 'INR', rate: 0.4 }]
    const h = new HomeConverter('INR', [{ from: 'EUR', to: 'INR', rate: 90 }], trips, tripRates)
    expect(h.convert(10, 'INR', 'eu')).toBe(10)
    expect(h.convert(10, 'CHF', 'eu')).toBeCloseTo(945) // CHF → EUR (trip) → INR (Settings)
    expect(h.convert(40, 'THB', 'th')).toBeCloseTo(100) // THB is the trip's; its own INR rate divides
    expect(h.convert(10, 'EUR', 'th')).toBe(900) // the Settings rate straight
    expect(h.convert(10, 'USD', 'th')).toBeNull()
    expect(new HomeConverter('INR', [{ from: 'INR', to: 'USD', rate: 0.0125 }], [], []).convert(1, 'USD', 'x')).toBeCloseTo(80)
  })
  it('replaces a pair and its inverse', () => {
    const l = withPairRate([{ from: 'INR', to: 'EUR', rate: 0.011 }], 'eur', 'inr', 90)
    expect(l).toEqual([{ from: 'EUR', to: 'INR', rate: 90 }])
    expect(withPairRate(l, 'EUR', 'INR', null)).toEqual([])
  })
  it('analyses a trip', () => {
    const trip = { start_date: '2026-01-01', end_date: '2026-01-04', budget: 1000, traveller_count: 2 }
    const list = [
      exp({ id: 'a', amount: 300, category_name: 'Hotel', category_icon: 'hotel', paid_by_traveller_id: 'p' }),
      exp({ id: 'b', amount: 100, category_name: 'Food', category_icon: 'food', date: '2026-01-02', split_type: 'EQUAL', paid_by_traveller_id: 'p' }),
      exp({ id: 'c', amount: 5, currency: 'USD' }),
    ]
    const splits = [{ expense_id: 'b', traveller_id: 'p', amount: 50 }, { expense_id: 'b', traveller_id: 'q', amount: 50 }] as ExpenseSplit[]
    const f = tripFinance(trip, list, splits, new Converter('INR', []), 2, '2026-01-02')
    expect(f.total).toBe(400)
    expect(f.unconverted.get('USD')).toBe(5)
    expect(f.averageDaily).toBe(200)
    expect(f.costPerPerson).toBe(200)
    expect(f.byPerson).toEqual([['p', 350], ['q', 50]])
    expect(f.essentials).toEqual({ accommodation: 300, transport: 0, food: 100 })
    expect(f.budgetUsed).toBe(0.4)
    expect(f.highest?.value).toBe(300)
  })
})
