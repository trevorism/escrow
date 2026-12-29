<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import WalletConnect from './WalletConnect.vue'
import OpenBounties from './OpenBounties.vue'
import LockBounty from './LockBounty.vue'
import BountyAction from './BountyAction.vue'
import { fetchScript, fetchOpenBounties, reasonFor } from '../bounties'
import { POLL_MILLIS, claimPaidByCheck, lockSubmitted, reconcile, sameUtxo, spendSubmitted } from '../pending'

const session = ref({ adapter: null, address: '', network: '' })
const script = ref(null)
const scriptError = ref('')

const bounties = ref([])
const selected = ref(null)
const loading = ref(false)
const listError = ref('')

const pending = ref([])
const closed = ref([])
const now = ref(Date.now())
let poller = null

const waitingOnTheChain = computed(() => pending.value.length > 0)

async function onConnected(connected) {
  session.value = connected
}

function select(bounty) {
  selected.value = bounty
}

async function loadBounties() {
  const network = session.value.network
  if (!network) return
  loading.value = true
  listError.value = ''
  try {
    const previous = bounties.value
    const current = await fetchOpenBounties(network)
    now.value = Date.now()
    const settled = reconcile({ pending: pending.value, closed: closed.value }, previous, current, now.value)
    pending.value = settled.pending
    closed.value = settled.closed
    bounties.value = current
    selected.value = current.find((bounty) => sameUtxo(bounty.utxo, selected.value?.utxo)) ?? null
  } catch (e) {
    listError.value = reasonFor(e)
  } finally {
    loading.value = false
  }
}

function onLocked(lock) {
  pending.value = [...pending.value, lockSubmitted(lock, Date.now())]
  loadBounties()
}

function onSettled(spend) {
  pending.value = [...pending.value, spendSubmitted(spend, Date.now())]
  loadBounties()
}

function onChecked(outcome) {
  const claim = claimPaidByCheck(outcome, selected.value, bounties.value)
  if (claim) {
    onSettled(claim)
  } else {
    loadBounties()
  }
}

function stopPolling() {
  clearInterval(poller)
  poller = null
}

watch(waitingOnTheChain, (waiting) => {
  if (waiting && !poller) {
    poller = setInterval(loadBounties, POLL_MILLIS)
  } else if (!waiting) {
    stopPolling()
  }
})

onUnmounted(stopPolling)

watch(
  () => session.value.network,
  async (network) => {
    script.value = null
    scriptError.value = ''
    bounties.value = []
    selected.value = null
    pending.value = []
    closed.value = []
    if (!network) return
    try {
      script.value = await fetchScript(network)
    } catch (e) {
      scriptError.value = reasonFor(e)
    }
    await loadBounties()
  }
)
</script>

<template>
  <div class="board">
    <wallet-connect @connected="onConnected" />

    <va-alert v-if="scriptError" color="danger" border="left" class="panel">{{ scriptError }}</va-alert>

    <template v-if="session.address">
      <open-bounties :bounties="bounties" :pending="pending" :closed="closed" :now="now"
                     :network="session.network" :selected="selected" :loading="loading" :error="listError"
                     @select="select" @refresh="loadBounties" />

      <bounty-action v-bind="session" :bounty="selected" @settled="onSettled" @checked="onChecked" />

      <lock-bounty v-bind="session" @locked="onLocked" />
    </template>

    <p v-if="script" class="where">
      Bounties live at <span class="address">{{ script.address }}</span>,
      validator <span class="address">{{ script.scriptHash }}</span>
    </p>
  </div>
</template>

<style scoped>
.board { padding-bottom: 3rem; }
.panel { max-width: 720px; margin: 1rem auto; }
.where {
  max-width: 960px;
  margin: 2rem auto 0;
  font-size: 0.8rem;
  line-height: 1.6;
  color: #777;
  text-align: center;
}
.address { font-family: monospace; word-break: break-all; }
</style>
