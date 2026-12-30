import { createApp } from 'vue'
import App from './App.vue'

import { TrevorismAuth } from '@trevorism/ui-auth'
import VueClickAway from 'vue3-click-away'
import { createVuestic } from 'vuestic-ui'
import config from '../vuestic.config.js'
import { createAppRouter } from './router'
import { MARKET, createMarket } from './market'
import './style.css'

const app = createApp(App)
app.use(createAppRouter())
app.use(TrevorismAuth)
app.use(VueClickAway)
app.use(createVuestic({ config }))
app.provide(MARKET, createMarket())
app.mount('#app')
