import { describe, expect, it } from 'vitest'
import { derived } from './ids'

describe('derived', () => {
  it('matches Java UUID.nameUUIDFromBytes', () => {
    // Values from jshell: UUID.nameUUIDFromBytes("travelogue:...".getBytes())
    expect(derived('day', '3f1c2b9a-1111-4222-8333-444455556666', '2026-01-05')).toBe(JAVA_DAY)
    expect(derived('u1', 'traveller', 'kiran')).toBe(JAVA_TRAVELLER)
  })
})

const JAVA_DAY = '1739d463-fd54-325a-bf61-a3d6573fc5ef'
const JAVA_TRAVELLER = '10b20fd2-7186-3bd2-b210-d20eff979f4c'
