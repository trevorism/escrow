import { describe, it, expect } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import { createAppRouter } from '../src/router'

async function routerAt(path) {
  const router = createAppRouter(createMemoryHistory())
  await router.push(path)
  return router
}

describe('the router', () => {
  it('gives every bounty a page of its own', async () => {
    const router = await routerAt('/bounty/aa11/1')

    expect(router.currentRoute.value.name).toBe('bounty')
    expect(router.currentRoute.value.params).toEqual({ txHash: 'aa11', index: '1' })
  })

  it('links to a bounty by its transaction alone', async () => {
    const router = await routerAt('/fund')

    expect(router.resolve({ name: 'bounty', params: { txHash: 'aa11' } }).fullPath).toBe('/bounty/aa11')
  })

  it('sends an unknown address home', async () => {
    const router = await routerAt('/nowhere/at/all')

    expect(router.currentRoute.value.name).toBe('home')
  })

  it('returns to where the reader was, or to the top of a new page', () => {
    const { scrollBehavior } = createAppRouter(createMemoryHistory()).options

    expect(scrollBehavior({}, {}, { left: 0, top: 640 })).toEqual({ left: 0, top: 640 })
    expect(scrollBehavior({}, {}, null)).toEqual({ top: 0 })
  })
})
