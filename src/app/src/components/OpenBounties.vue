<script setup>
import { computed } from 'vue'
import { adaOf, explorerUrl } from '../bounties'
import { isOverdue, spendOn } from '../pending'

const props = defineProps({
  bounties: { type: Array, default: () => [] },
  pending: { type: Array, default: () => [] },
  closed: { type: Array, default: () => [] },
  now: { type: Number, default: () => Date.now() },
  network: { type: String, default: 'preprod' },
  selected: { type: Object, default: null },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' }
})

const emit = defineEmits(['select', 'refresh'])

const pendingLocks = computed(() => props.pending.filter((entry) => entry.kind === 'lock'))
const anythingToShow = computed(
  () => props.bounties.length > 0 || pendingLocks.value.length > 0 || props.closed.length > 0
)

function isSelected(bounty, selected) {
  return selected?.utxo?.txHash === bounty.utxo.txHash && selected?.utxo?.outputIndex === bounty.utxo.outputIndex
}

function shorten(value) {
  return value && value.length > 16 ? `${value.slice(0, 8)}…${value.slice(-6)}` : value
}

function when(deadline) {
  return new Date(Number(deadline)).toLocaleString()
}

function spendingNow(bounty) {
  return spendOn(bounty, props.pending)
}

function waitingLabel(entry) {
  return isOverdue(entry, props.now)
    ? 'Still not on chain after 10 minutes; check the transaction'
    : 'Waiting for the chain'
}

function spendLabel(entry) {
  const what = entry.kind === 'refund' ? 'Refund' : 'Claim'
  return isOverdue(entry, props.now) ? `${what} still not on chain; check the transaction` : `${what} submitted`
}
</script>

<template>
  <va-card class="panel">
    <va-card-title>
      Open bounties
      <span v-if="pending.length" class="watching">watching the chain…</span>
      <va-button class="refresh" size="small" preset="secondary" :loading="loading" @click="emit('refresh')">
        Refresh
      </va-button>
    </va-card-title>
    <va-card-content>
      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
      <p v-else-if="loading && !anythingToShow" class="empty">Reading the escrow address…</p>
      <p v-else-if="!anythingToShow" class="empty">
        Nothing is locked here yet. Fund one below and it will show up once the transaction settles.
      </p>

      <table v-else class="bounties">
        <thead>
          <tr>
            <th>Feed</th>
            <th>Subject</th>
            <th>Pays on</th>
            <th class="right">Reward</th>
            <th>Deadline</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="entry in pendingLocks" :key="`lock-${entry.transactionId}`" class="pending">
            <td v-if="entry.workItem"><a :href="entry.workItem.url" target="_blank" rel="noreferrer">{{ entry.workItem.title }}</a></td>
            <td v-else>{{ entry.feedName }}</td>
            <td v-if="entry.workItem" class="ref">{{ entry.workItem.ref }}</td>
            <td v-else class="mono">{{ shorten(entry.subjectHex) }}</td>
            <td>{{ entry.required }}</td>
            <td class="right">{{ adaOf(entry.lovelace) }} ADA</td>
            <td>{{ when(entry.deadline) }}</td>
            <td class="status">
              <span class="tag waiting">{{ waitingLabel(entry) }}</span>
              <a :href="explorerUrl(network, entry.transactionId)" target="_blank" rel="noreferrer">lock</a>
            </td>
          </tr>

          <tr v-for="bounty in bounties" :key="`${bounty.utxo.txHash}#${bounty.utxo.outputIndex}`"
              :class="{ chosen: isSelected(bounty, selected), expired: bounty.expired, pending: spendingNow(bounty) }">
            <td v-if="bounty.workItem" :title="bounty.feedName">
              <a :href="bounty.workItem.url" target="_blank" rel="noreferrer">{{ bounty.workItem.title }}</a>
            </td>
            <td v-else>{{ bounty.feedName }}</td>
            <td v-if="bounty.workItem" class="ref">{{ bounty.workItem.ref }}</td>
            <td v-else class="mono">{{ shorten(bounty.subjectHex) }}</td>
            <td>{{ bounty.required }}</td>
            <td class="right">{{ adaOf(bounty.lovelace) }} ADA</td>
            <td>
              {{ when(bounty.deadline) }}
              <span v-if="bounty.expired" class="tag">expired</span>
            </td>
            <td class="status">
              <template v-if="spendingNow(bounty)">
                <span class="tag waiting">{{ spendLabel(spendingNow(bounty)) }}</span>
                <a :href="explorerUrl(network, spendingNow(bounty).transactionId)" target="_blank"
                   rel="noreferrer">transaction</a>
              </template>
              <va-button v-else size="small" :preset="isSelected(bounty, selected) ? 'primary' : 'secondary'"
                         @click="emit('select', bounty)">
                {{ isSelected(bounty, selected) ? 'Selected' : 'Select' }}
              </va-button>
            </td>
          </tr>

          <tr v-for="entry in closed" :key="`closed-${entry.bounty.utxo.txHash}#${entry.bounty.utxo.outputIndex}`"
              class="closed">
            <td v-if="entry.bounty.workItem">{{ entry.bounty.workItem.title }}</td>
            <td v-else>{{ entry.bounty.feedName }}</td>
            <td v-if="entry.bounty.workItem" class="ref">{{ entry.bounty.workItem.ref }}</td>
            <td v-else class="mono">{{ shorten(entry.bounty.subjectHex) }}</td>
            <td>{{ entry.bounty.required }}</td>
            <td class="right">{{ adaOf(entry.bounty.lovelace) }} ADA</td>
            <td>{{ when(entry.bounty.deadline) }}</td>
            <td class="status">
              <span class="tag done">{{ entry.kind === 'refunded' ? 'Refunded' : 'Paid out' }}</span>
              <a v-if="entry.transactionId" :href="explorerUrl(network, entry.transactionId)" target="_blank"
                 rel="noreferrer">transaction</a>
            </td>
          </tr>
        </tbody>
      </table>
    </va-card-content>
  </va-card>
</template>

<style scoped>
.panel { max-width: 960px; margin: 1rem auto; }
.refresh { float: right; }
.watching { margin-left: 0.6rem; font-size: 0.8rem; font-weight: normal; color: #888; }
.bounties { width: 100%; border-collapse: collapse; }
.bounties th, .bounties td { text-align: left; padding: 0.4rem 0.6rem; border-bottom: 1px solid #eee; }
.right { text-align: right; }
.mono { font-family: monospace; }
.ref { color: #777; font-size: 0.85rem; }
.chosen { background: #f3f7ff; }
.expired { opacity: 0.7; }
.pending { background: #fffbea; }
.closed { opacity: 0.75; }
.status a { margin-left: 0.4rem; font-size: 0.8rem; }
.tag { margin-left: 0.4rem; font-size: 0.75rem; text-transform: uppercase; color: #a33; }
.tag.waiting { color: #8a6d00; }
.tag.done { color: #2e7d32; }
.empty { margin: 0.5rem 0; }
.problem { word-break: break-all; }
</style>
