import { describe, expect, it } from 'vitest'
import { ageShort, ageText, beanPhase, restText } from '../src/domain/beanAge'

describe('the age of beans', () => {
  it('rests for two weeks and is in its prime until six', () => {
    expect([0, 13, 14, 42, 43].map(beanPhase)).toEqual(['resting', 'resting', 'prime', 'prime', 'old'])
  })
  it('counts down to the day the beans are ready', () => {
    expect([0, 5, 13, 14, 50].map(ageText)).toEqual(['Ready in 14 days', 'Ready in 9 days', 'Ready tomorrow', '14 d off roast', '50 d off roast'])
    expect([5, 13, 14].map(ageShort)).toEqual(['Ready in 9 d', 'Ready in 1 d', '14 d'])
    expect([5, 20, 50].map((d) => restText(d, 'Jan 4'))).toEqual(['Best from Jan 4, two weeks after roasting', 'Rested and in its prime', 'Past its prime, drink it soon'])
  })
})
