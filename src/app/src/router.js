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

export function createAppRouter(history = createWebHashHistory()) {
  return createRouter({
    history,
    routes,
    scrollBehavior(to, from, saved) {
      return saved ?? { top: 0 }
    }
  })
}
