import { describe, expect, it } from 'vitest'

import { flattenDocsToc, withoutTitleHeading } from './_docs-body'

describe('withoutTitleHeading (GOU-3993)', () => {
  it('drops the leading h1 of a minimark body and keeps the rest', () => {
    const body = {
      type: 'minimark',
      value: [
        ['h1', { id: 'impact-score-overview' }, 'Impact Score overview'],
        ['p', {}, 'Intro'],
        ['h2', { id: 'key-ideas' }, 'Key ideas'],
      ],
      toc: { links: [] },
    }

    expect(withoutTitleHeading(body)).toEqual({
      type: 'minimark',
      value: [
        ['p', {}, 'Intro'],
        ['h2', { id: 'key-ideas' }, 'Key ideas'],
      ],
      toc: { links: [] },
    })
    expect(body.value).toHaveLength(3)
  })

  it('turns any later top-level h1 into an h2', () => {
    const body = {
      type: 'minimark',
      value: [
        ['p', {}, 'Before'],
        ['h1', { id: 'title' }, 'Title'],
        ['h1', { id: 'second' }, 'Second'],
      ],
    }

    expect(withoutTitleHeading(body).value).toEqual([
      ['p', {}, 'Before'],
      ['h2', { id: 'second' }, 'Second'],
    ])
  })

  it('drops the leading h1 of an MDC tree', () => {
    const body = {
      type: 'root',
      children: [
        { type: 'element', tag: 'h1', props: {}, children: [] },
        { type: 'element', tag: 'p', props: {}, children: [] },
      ],
    }

    expect(withoutTitleHeading(body).children).toEqual([
      { type: 'element', tag: 'p', props: {}, children: [] },
    ])
  })

  it('leaves a body without h1 unchanged', () => {
    const body = { type: 'minimark', value: [['p', {}, 'Text']] }

    expect(withoutTitleHeading(body)).toEqual(body)
    expect(withoutTitleHeading(undefined)).toBeUndefined()
  })
})

describe('flattenDocsToc (GOU-3993)', () => {
  const body = {
    toc: {
      links: [
        {
          id: 'principles',
          text: 'Principles',
          depth: 2,
          children: [
            {
              id: 'weights',
              text: 'Weights',
              depth: 3,
              children: [{ id: 'detail', text: 'Detail', depth: 4 }],
            },
          ],
        },
        { id: 'sources', text: 'Sources', depth: 2 },
        { id: 'empty', text: '  ', depth: 2 },
      ],
    },
  }

  it('lists h2 and nested h3 labels, in order, with their text', () => {
    expect(flattenDocsToc(body, 3)).toEqual([
      { id: 'principles', text: 'Principles', depth: 2 },
      { id: 'weights', text: 'Weights', depth: 3 },
      { id: 'sources', text: 'Sources', depth: 2 },
    ])
  })

  it('stops at the requested depth', () => {
    expect(flattenDocsToc(body, 2).map(entry => entry.id)).toEqual([
      'principles',
      'sources',
    ])
  })

  it('returns an empty list without toc', () => {
    expect(flattenDocsToc(undefined, 3)).toEqual([])
    expect(flattenDocsToc({ toc: {} }, 3)).toEqual([])
  })
})
