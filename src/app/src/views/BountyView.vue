<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useMarket } from '../market'
import { claimPaidByCheck } from '../pending'
import {
  contributionLabel, dateOf, explorerUrl, fetchWorkResolution, formatAda, itemLabel, timeLeft, workItemIdOf
} from '../bounties'
import SolvePanel from '../components/SolvePanel.vue'
import CheckNow from '../components/CheckNow.vue'
import ReclaimPanel from '../components/ReclaimPanel.vue'
import BadgeSnippet from '../components/BadgeSnippet.vue'

const props = defineProps({
  txHash: { type: String, required: true },
  index: { type: String, default: '' }
})

const TRANSACTION_ID = /^[0-9a-f]{64}$/i
const OUTPUT_INDEX = /^\d*$/

const market = useMarket()
const router = useRouter()
const state = market.state

const incomplete = computed(() => !TRANSACTION_ID.test(props.txHash) || !OUTPUT_INDEX.test(props.index))
const bounty = computed(() => market.find(props.txHash, props.index))
const closed = computed(() => (bounty.value ? null : market.closedEntry(props.txHash, props.index)))
const locking = computed(() => (bounty.value || closed.value ? null : market.pendingLock(props.txHash)))
const shown = computed(() => bounty.value ?? closed.value?.bounty ?? locking.value)
const item = computed(() => shown.value?.workItem ?? null)
const itemId = computed(() => workItemIdOf(bounty.value))
const pageUrl = computed(() =>
  new URL(router.resolve({ name: 'bounty', params: { txHash: props.txHash, index: props.index } }).href, window.location.href).href
)
const spending = computed(() => (bounty.value ? market.spendingOn(bounty.value) : null))
const resolution = ref(null)
const solved = computed(() => Boolean(resolution.value?.resolved))

const status = computed(() => {
  if (locking.value) return 'Locking'
  if (closed.value) return closed.value.kind === 'refunded' ? 'Refunded' : 'Paid out'
  if (spending.value) return spending.value.kind === 'refund' ? 'Refund on its way' : 'Payout on its way'
  if (bounty.value?.expired) return 'Expired'
  if (solved.value) return 'Solved, paying out'
  return timeLeft(bounty.value?.deadline, state.now)
})

const steps = computed(() => {
  const paidOut = closed.value?.kind === 'paid'
  return [
    {
      name: 'Funded',
      done: !locking.value,
      detail: bounty.value?.openedAt ? `Locked ${dateOf(bounty.value.openedAt)}` : 'The reward is locked in the contract'
    },
    {
      name: 'Solved',
      done: solved.value || paidOut,
      detail: solved.value
        ? `By ${contributionLabel(resolution.value.contribution?.ref)}`
        : 'A merged pull request closes the issue'
    },
    {
      name: 'Paid',
      done: paidOut,
      detail: spending.value?.kind === 'claim' ? 'Payout on its way' : 'The contract pays the author'
    }
  ]
})

async function readResolution(id) {
  resolution.value = null
  if (!id) {
    return
  }
  try {
    resolution.value = await fetchWorkResolution(id)
  } catch (e) {
    resolution.value = null
  }
}

watch(itemId, readResolution, { immediate: true })

function onChecked(outcome) {
  const claim = claimPaidByCheck(outcome, bounty.value, state.bounties)
  if (claim) {
    market.spent(claim)
  } else {
    market.load()
  }
  readResolution(itemId.value)
}
</script>

<template>
  <div class="mx-auto max-w-3xl px-4 py-8 sm:px-6">
    <router-link :to="{ name: 'bounties' }" class="text-sm text-blue-700 hover:underline">← All bounties</router-link>

    <section v-if="incomplete" class="incomplete mt-8 rounded-xl border border-slate-200 bg-white p-6">
      <h1 class="text-xl font-semibold text-slate-900">This link looks incomplete</h1>
      <p class="mt-2 text-slate-600">
        A bounty link ends in the 64-character id of the transaction that locked it, and this one doesn't. Long links
        are often cut off when they're copied: copy the whole link again, or find the bounty in the list.
      </p>
      <p class="mt-4">
        <router-link :to="{ name: 'bounties' }" class="text-blue-700 hover:underline">Browse open bounties</router-link>
      </p>
    </section>

    <p v-else-if="!state.loaded && !shown" class="reading mt-8 text-slate-500">Reading the chain…</p>

    <template v-else-if="shown">
      <header class="mt-4">
        <div class="flex flex-wrap items-center gap-x-4 gap-y-2">
          <span class="reward text-4xl font-bold tabular-nums text-emerald-700">{{ formatAda(shown.lovelace) }} ADA</span>
          <span class="status rounded-full bg-slate-200 px-3 py-1 text-sm font-medium text-slate-700">{{ status }}</span>
        </div>
        <h1 class="title mt-3 text-2xl font-semibold text-slate-900">{{ item?.title ?? shown.feedName }}</h1>
        <p v-if="item" class="mt-1">
          <a :href="item.url" target="_blank" rel="noreferrer" class="issue-link text-blue-700 hover:underline">
            {{ itemLabel(item.ref) }} on GitHub ↗
          </a>
        </p>
      </header>

      <ol class="progress mt-6 grid gap-2 sm:grid-cols-3">
        <li v-for="step in steps" :key="step.name" class="rounded-lg border p-3"
            :class="step.done ? 'border-emerald-200 bg-emerald-50' : 'border-slate-200 bg-white'">
          <p class="font-medium" :class="step.done ? 'text-emerald-800' : 'text-slate-700'">
            <span aria-hidden="true">{{ step.done ? '✓' : '○' }}</span> {{ step.name }}
          </p>
          <p class="mt-1 text-sm text-slate-500">{{ step.detail }}</p>
        </li>
      </ol>

      <section v-if="locking" class="locking mt-6 rounded-xl border border-amber-200 bg-amber-50 p-6 text-slate-700">
        Waiting for the lock to reach the chain. This page fills in once it lands, usually within a minute.
        <a :href="explorerUrl(state.network, txHash)" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">
          See the transaction
        </a>
      </section>

      <section v-else-if="closed" class="closed mt-6 rounded-xl border border-emerald-200 bg-emerald-50 p-6 text-slate-700">
        {{ closed.kind === 'refunded' ? 'The reward went back to its funder.' : 'The reward was paid to the solver.' }}
        <a v-if="closed.transactionId" :href="explorerUrl(state.network, closed.transactionId)" target="_blank"
           rel="noreferrer" class="text-blue-700 hover:underline">See the transaction</a>
      </section>

      <template v-else>
        <section v-if="spending" class="spending mt-6 rounded-xl border border-amber-200 bg-amber-50 p-6 text-slate-700">
          {{ spending.kind === 'refund' ? 'The refund' : 'The payout' }} has been submitted and should land within a
          minute.
          <a :href="explorerUrl(state.network, spending.transactionId)" target="_blank" rel="noreferrer"
             class="text-blue-700 hover:underline">See the transaction</a>
        </section>
        <reclaim-panel v-else-if="bounty.expired" class="mt-6" :bounty="bounty" :network="state.network" />
        <template v-else-if="item && itemId">
          <section v-if="solved" class="solved mt-6 rounded-xl border border-emerald-200 bg-emerald-50 p-6 text-slate-700">
            Solved by
            <a :href="resolution.contribution?.url" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">
              {{ contributionLabel(resolution.contribution?.ref) }}</a>
            on {{ dateOf(resolution.resolvedAt) }}. The oracle pays the address its author named; if nothing has
            arrived, check now.
          </section>
          <solve-panel v-else class="mt-6" :item="item" :network="state.network" />
          <check-now class="mt-6" :network="state.network" :item-id="itemId" @checked="onChecked" />
        </template>
        <section v-else class="feed mt-6 rounded-xl border border-slate-200 bg-white p-6 text-slate-700">
          This bounty pays when the {{ bounty.feedName }} feed reports {{ bounty.required }}. The oracle settles it on
          its own.
        </section>
      </template>

      <details v-if="bounty" class="chain mt-8 rounded-xl border border-slate-200 bg-white p-4 text-sm text-slate-600">
        <summary class="cursor-pointer font-medium text-slate-800">On chain</summary>
        <dl class="mt-3 grid gap-x-4 gap-y-2 sm:grid-cols-[10rem_1fr]">
          <dt class="text-slate-500">Locked in</dt>
          <dd class="break-all font-mono">
            <a :href="explorerUrl(state.network, bounty.utxo.txHash)" target="_blank" rel="noreferrer"
               class="text-blue-700 hover:underline">{{ bounty.utxo.txHash }}#{{ bounty.utxo.outputIndex }}</a>
          </dd>
          <dt class="text-slate-500">Deadline</dt>
          <dd>{{ dateOf(bounty.deadline) }}</dd>
          <dt class="text-slate-500">Funder key</dt>
          <dd class="break-all font-mono">{{ bounty.funderKeyHash }}</dd>
          <dt class="text-slate-500">Oracle feed</dt>
          <dd class="break-all font-mono">{{ bounty.feedName }}</dd>
        </dl>
      </details>

      <details v-if="bounty && itemId" class="issue-badge mt-4 rounded-xl border border-slate-200 bg-white p-4 text-sm text-slate-600">
        <summary class="cursor-pointer font-medium text-slate-800">Badge for the issue</summary>
        <p class="mt-3">
          Paste it into the issue to show the reward to whoever reads it. It reads from the chain, so it stays current.
        </p>
        <badge-snippet class="mt-3" :item-id="itemId" :network="state.network" :page-url="pageUrl" />
      </details>
    </template>

    <section v-else class="missing mt-8 rounded-xl border border-slate-200 bg-white p-6">
      <h1 class="text-xl font-semibold text-slate-900">This bounty is not open</h1>
      <p class="mt-2 text-slate-600">
        Nothing is locked at that output any more. It may have been paid out or taken back; the chain keeps the full
        history.
      </p>
      <p class="mt-4 flex flex-wrap gap-4">
        <a :href="explorerUrl(state.network, txHash)" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">
          See the transaction ↗
        </a>
        <router-link :to="{ name: 'bounties' }" class="text-blue-700 hover:underline">Browse open bounties</router-link>
      </p>
    </section>
  </div>
</template>
