import { createRouter, createWebHashHistory } from 'vue-router'
import HomeView from './views/HomeView.vue'
import FundView from './views/FundView.vue'
import BountyView from './views/BountyView.vue'

export const routes = [
  { path: '/', name: 'home', component: HomeView },
  { path: '/bounties', name: 'bounties', component: HomeView },
  { path: '/fund', name: 'fund', component: FundView },
  { path: '/bounty/:txHash/:index?', name: 'bounty', component: BountyView, props: true },
  { path: '/:unknown(.*)*', redirect: '/' }
]

const HOME_PAGE = ['home', 'bounties']

function scrollFor(to, from, saved) {
  if (saved) {
    return saved
  }
  if (to.name === 'bounties') {
    return { el: '#bounties', top: 16, behavior: HOME_PAGE.includes(from.name) ? 'smooth' : 'auto' }
  }
  return { top: 0 }
}

export function createAppRouter(history = createWebHashHistory()) {
  return createRouter({ history, routes, scrollBehavior: scrollFor })
}
