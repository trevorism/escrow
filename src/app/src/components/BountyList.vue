<script setup>
import { computed } from 'vue'
import { bountyRoute, explorerUrl, formatAda, itemLabel, timeLeft } from '../bounties'
import { isOverdue, spendOn } from '../pending'

const props = defineProps({
  bounties: { type: Array, default: () => [] },
  pending: { type: Array, default: () => [] },
  closed: { type: Array, default: () => [] },
  now: { type: Number, default: () => Date.now() },
  network: { type: String, default: 'preprod' },
  loaded: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' }
})

const emit = defineEmits(['refresh'])

const pendingLocks = computed(() => props.pending.filter((entry) => entry.kind === 'lock'))
const ordered = computed(() =>
  [...props.bounties].sort((one, other) => Number(one.expired) - Number(other.expired) || Number(other.lovelace) - Number(one.lovelace))
)
const anythingToShow = computed(() => ordered.value.length + pendingLocks.value.length + props.closed.length > 0)

function titleOf(bounty) {
  return bounty.workItem?.title ?? bounty.feedName
}

function whereOf(bounty) {
  return bounty.workItem ? itemLabel(bounty.workItem.ref) : `pays when ${bounty.feedName} reports ${bounty.required}`
}

function statusOf(bounty) {
  const spend = spendOn(bounty, props.pending)
  if (spend) {
    const what = spend.kind === 'refund' ? 'Refund' : 'Payout'
    return isOverdue(spend, props.now) ? `${what} still not on chain` : `${what} on its way`
  }
  return bounty.expired ? 'Expired' : timeLeft(bounty.deadline, props.now)
}
</script>

<template>
  <section class="board">
    <div class="mb-4 flex items-center gap-3">
      <h2 class="text-2xl font-semibold text-slate-900">Open bounties</h2>
      <span v-if="pending.length" class="watching text-sm text-slate-500">watching the chain…</span>
      <va-button class="refresh ml-auto" preset="secondary" size="small" :loading="loading" @click="emit('refresh')">
        Refresh
      </va-button>
    </div>

    <va-alert v-if="error" color="danger" border="left" class="problem break-all">{{ error }}</va-alert>
    <p v-else-if="!loaded" class="empty rounded-xl border border-dashed border-slate-300 p-8 text-center text-slate-500">
      Reading the escrow contract…
    </p>
    <div v-else-if="!anythingToShow" class="empty rounded-xl border border-dashed border-slate-300 p-8 text-center">
      <p class="text-slate-700">No bounties are open right now.</p>
      <p class="mt-1 text-slate-500">
        Have an issue you want fixed?
        <router-link :to="{ name: 'fund' }" class="font-medium text-blue-700 hover:underline">Fund the first one</router-link>.
      </p>
    </div>

    <ul v-else class="divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
      <li v-for="entry in pendingLocks" :key="`lock-${entry.transactionId}`" class="row locking">
        <div class="flex items-center gap-4 bg-amber-50 px-4 py-3">
          <span class="reward w-24 shrink-0 text-lg font-bold tabular-nums text-amber-700">{{ formatAda(entry.lovelace) }} ADA</span>
          <div class="min-w-0 flex-1">
            <p class="truncate font-medium text-slate-900">{{ entry.workItem?.title ?? entry.feedName }}</p>
            <p class="truncate text-sm text-slate-500">{{ entry.workItem ? itemLabel(entry.workItem.ref) : entry.feedName }}</p>
          </div>
          <span class="status text-sm text-amber-700">
            {{ isOverdue(entry, now) ? 'Still not on chain' : 'Locking…' }}
            <a :href="explorerUrl(network, entry.transactionId)" target="_blank" rel="noreferrer"
               class="ml-1 text-blue-700 hover:underline">transaction</a>
          </span>
        </div>
      </li>

      <li v-for="bounty in ordered" :key="`${bounty.utxo.txHash}#${bounty.utxo.outputIndex}`" class="row open">
        <router-link :to="bountyRoute(bounty)"
                     class="flex items-center gap-4 px-4 py-3 transition hover:bg-slate-50"
                     :class="{ 'opacity-60': bounty.expired }">
          <span class="reward w-24 shrink-0 text-lg font-bold tabular-nums"
                :class="bounty.expired ? 'text-slate-500' : 'text-emerald-700'">{{ formatAda(bounty.lovelace) }} ADA</span>
          <div class="min-w-0 flex-1">
            <p class="title line-clamp-2 font-medium text-slate-900">{{ titleOf(bounty) }}</p>
            <p class="truncate text-sm text-slate-500">
              <span class="where">{{ whereOf(bounty) }}</span> ·
              <span class="status" :class="{ 'text-amber-700': bounty.expired }">{{ statusOf(bounty) }}</span>
            </p>
          </div>
          <span aria-hidden="true" class="text-xl text-slate-400">›</span>
        </router-link>
      </li>

      <li v-for="entry in closed" :key="`closed-${entry.bounty.utxo.txHash}#${entry.bounty.utxo.outputIndex}`" class="row closed">
        <div class="flex items-center gap-4 px-4 py-3 opacity-70">
          <span class="reward w-24 shrink-0 text-lg font-bold tabular-nums text-slate-500">{{ formatAda(entry.bounty.lovelace) }} ADA</span>
          <div class="min-w-0 flex-1">
            <p class="truncate font-medium text-slate-900">{{ titleOf(entry.bounty) }}</p>
            <p class="truncate text-sm text-slate-500">{{ whereOf(entry.bounty) }}</p>
          </div>
          <span class="status text-sm font-medium text-emerald-700">
            {{ entry.kind === 'refunded' ? 'Refunded' : 'Paid out' }}
            <a v-if="entry.transactionId" :href="explorerUrl(network, entry.transactionId)" target="_blank"
               rel="noreferrer" class="ml-1 font-normal text-blue-700 hover:underline">transaction</a>
          </span>
        </div>
      </li>
    </ul>
  </section>
</template>
