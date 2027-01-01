<script setup>
import { computed, ref } from 'vue'
import { useAuth } from '@trevorism/ui-auth'
import { useMarket } from '../market'
import { dateOf, explorerUrl, formatAda, prepareRefund, reasonFor, signAndSubmit } from '../bounties'
import { paymentKeyHashOf } from '../wallets'
import WalletConnect from './WalletConnect.vue'

const props = defineProps({
  bounty: { type: Object, required: true },
  network: { type: String, default: 'preprod' }
})

const market = useMarket()
const { isAuthenticated, login } = useAuth()

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

const wallet = computed(() => market.state.wallet)
const isFunder = computed(() =>
  (wallet.value?.addresses ?? [wallet.value?.address]).some((address) => paymentKeyHashOf(address) === props.bounty.funderKeyHash)
)

async function reclaim() {
  busy.value = true
  error.value = ''
  try {
    const fundingUtxos = await wallet.value.adapter.coins()
    if (!fundingUtxos.length) {
      throw new Error('Reclaiming costs a network fee, and this wallet has no free coins to pay it. Add about 5 ADA to it, then try again.')
    }
    const unsigned = await prepareRefund({
      network: props.network,
      refundAddress: wallet.value.address,
      bountyUtxo: props.bounty.utxo,
      fundingUtxos,
      collateralUtxos: await wallet.value.adapter.collateral()
    })
    const result = await signAndSubmit(wallet.value.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
    market.spent({ kind: 'refund', transactionId: result.transactionId, utxo: props.bounty.utxo })
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="reclaim rounded-xl border border-amber-200 bg-amber-50 p-6">
    <h2 class="text-xl font-semibold text-slate-900">This bounty expired</h2>
    <p class="mt-1 text-slate-700">
      Its deadline passed on {{ dateOf(bounty.deadline) }} without a payout, so no pull request can claim it now. The
      wallet that funded it can take the {{ formatAda(bounty.lovelace) }} ADA back.
    </p>
    <div class="mt-4">
      <va-alert v-if="transactionId" color="success" border="left" class="done break-all">
        Reclaimed.
        <a :href="explorerUrl(network, transactionId)" target="_blank" rel="noreferrer">{{ transactionId }}</a>
      </va-alert>
      <div v-else class="space-y-3">
        <wallet-connect>Connect the wallet that funded it.</wallet-connect>
        <p v-if="wallet && !isFunder" class="not-funder text-slate-700">
          This wallet did not fund the bounty, so it cannot take it back. Use the wallet, or the account, that locked it.
        </p>
        <va-button v-else-if="wallet && !isAuthenticated" class="log-in" @click="login()">Log in to reclaim</va-button>
        <va-button v-else-if="wallet" class="go" :loading="busy" @click="reclaim">
          Reclaim {{ formatAda(bounty.lovelace) }} ADA
        </va-button>
      </div>
      <va-alert v-if="error" color="danger" border="left" class="problem mt-3 break-all">{{ error }}</va-alert>
    </div>
  </section>
</template>
