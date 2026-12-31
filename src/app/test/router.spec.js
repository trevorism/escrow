import { describe, it, expect, vi, afterEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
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

  it('opens the bounties route at the board, gliding there from the home page and jumping from elsewhere', () => {
    const { scrollBehavior } = createAppRouter(createMemoryHistory()).options

    expect(scrollBehavior({ name: 'bounties' }, { name: 'home' }, null)).toEqual({ el: '#bounties', top: 16, behavior: 'smooth' })
    expect(scrollBehavior({ name: 'bounties' }, { name: 'bounties' }, null)).toEqual({ el: '#bounties', top: 16, behavior: 'smooth' })
    expect(scrollBehavior({ name: 'bounties' }, { name: 'bounty' }, null)).toEqual({ el: '#bounties', top: 16, behavior: 'auto' })
  })

  describe('in the page', () => {
    afterEach(() => {
      document.body.innerHTML = ''
      vi.restoreAllMocks()
    })

    function boardAt(top) {
      document.body.innerHTML = '<div id="bounties"></div>'
      document.getElementById('bounties').getBoundingClientRect = () => ({ top, left: 0 })
    }

    function scrolledTo(scrollTo) {
      const [first, second] = scrollTo.mock.calls.at(-1)
      return typeof first === 'object' ? first.top : second
    }

    it('scrolls to the board from the top of the home page', async () => {
      boardAt(900)
      const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
      const router = await routerAt('/')

      await router.push('/bounties')
      await flushPromises()

      expect(scrolledTo(scrollTo)).toBe(884)
    })

    it('scrolls to the board again when asked while already there', async () => {
      boardAt(900)
      const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
      const router = await routerAt('/bounties')
      await flushPromises()
      scrollTo.mockClear()

      await router.push('/bounties')
      await flushPromises()

      expect(scrollTo).toHaveBeenCalledTimes(1)
      expect(scrolledTo(scrollTo)).toBe(884)
    })
  })

  it('returns to where the reader was, or to the top of a new page', () => {
    const { scrollBehavior } = createAppRouter(createMemoryHistory()).options

    expect(scrollBehavior({}, {}, { left: 0, top: 640 })).toEqual({ left: 0, top: 640 })
    expect(scrollBehavior({}, {}, null)).toEqual({ top: 0 })
  })
})
