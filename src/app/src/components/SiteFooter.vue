<script setup>
import { useMarket } from '../market'
import { explorerAddressUrl } from '../bounties'

const { state } = useMarket()
</script>

<template>
  <footer class="border-t border-slate-200 bg-white">
    <div class="mx-auto max-w-5xl space-y-2 px-4 py-8 text-sm text-slate-500 sm:px-6">
      <p v-if="state.script" class="break-all">
        Bounties on {{ state.network }} are held by the contract at
        <a :href="explorerAddressUrl(state.network, state.script.address)" target="_blank" rel="noreferrer"
           class="font-mono text-slate-700 hover:underline">{{ state.script.address }}</a>,
        validator <span class="font-mono text-slate-700">{{ state.script.scriptHash }}</span>.
      </p>
      <p class="flex flex-wrap gap-x-4 gap-y-1">
        <a href="https://github.com/trevorism/attest/blob/master/TRUST.md" target="_blank" rel="noreferrer"
           class="text-blue-700 hover:underline">What you have to trust</a>
        <a href="https://github.com/trevorism/attest/blob/master/WORK_BOUNTIES.md" target="_blank" rel="noreferrer"
           class="text-blue-700 hover:underline">How work bounties are designed</a>
        <a href="https://github.com/trevorism/escrow" target="_blank" rel="noreferrer"
           class="text-blue-700 hover:underline">Source</a>
      </p>
    </div>
  </footer>
</template>
