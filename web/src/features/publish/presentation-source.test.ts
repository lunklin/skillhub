import { describe, it, expect } from 'vitest'
import { presentationPayload, publishedOverrides } from './presentation-source'
describe('independent presentation choices', () => {
  it.each([
    ['package', 'package', undefined, undefined, true],
    ['package', 'custom', '', 'O', false],
    ['custom', 'package', 'S', '', false],
    ['custom', 'custom', 'S', 'O', false],
  ] as const)('encodes a %s summary and %s overview independently', (short, overview, summaryValue, overviewValue, reset) => {
    expect(presentationPayload(short, overview, 'S', 'O')).toEqual({
      shortDescription: summaryValue,
      overview: overviewValue,
      resetPresentation: reset,
    })
  })
  it('inherits explicit overrides, never freezes defaults', () => {
    expect(publishedOverrides(JSON.stringify({shortDescriptionOverride:'Custom',frontmatter:{metadata:{overview:'Default'}}}))).toEqual({short:'Custom',overview:undefined})
    expect(publishedOverrides('bad')).toEqual({})
  })
})
