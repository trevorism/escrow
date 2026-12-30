<script setup>
import { onMounted, onUnmounted } from 'vue'
import { MenuBar } from '@trevorism/ui-header-bar'
import { useMarket } from './market'
import SiteFooter from './components/SiteFooter.vue'

const market = useMarket()

onMounted(() => {
  market.load()
  market.loadTerms()
})

onUnmounted(market.stop)
</script>

<template>
  <menu-bar></menu-bar>
  <main class="min-h-screen bg-slate-50 pb-16 text-slate-800">
    <router-view />
  </main>
  <site-footer />
</template>
