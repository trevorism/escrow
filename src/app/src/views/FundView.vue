<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '@trevorism/ui-auth'
import { useMarket } from '../market'
import {
  dateOf, describeWorkItem, explorerUrl, formatAda, itemLabel, prepareLock, reasonFor, settlementFeeOwed, signAndSubmit
} from '../bounties'
import WalletConnect from '../components/WalletConnect.vue'
import BadgeSnippet from '../components/BadgeSnippet.vue'

const DAY = 86_400_000
const NETWORK_FEE_AND_CHANGE_LOVELACE = 2_000_000
const REWARDS = [25, 50, 100]
const DEADLINES = [
  { id: 'week', label: '1 week', days: 7 },
  { id: 'fortnight', label: '2 weeks', days: 14 },
  { id: 'month', label: '1 month', days: 30 },
  { id: 'quarter', label: '3 months', days: 90 },
  { id: 'custom', label: 'Pick a date' }
]
const GITHUB_ISSUE = /^https:\/\/github\.com\/[^/\s]+\/[^/\s]+\/issues\/[1-9][0-9]*\/?$/

const route = useRoute()
const router = useRouter()
const market = useMarket()
const state = market.state
const { isAuthenticated, login } = useAuth()

const issue = ref(queryText('issue'))
const item = ref(null)
const lookingUp = ref(false)
const lookupError = ref('')
const ada = ref(Number(queryText('ada')) > 0 ? Number(queryText('ada')) : 50)
const deadlineChoice = ref(DEADLINES.some((choice) => choice.id === queryText('within')) ? queryText('within') : 'month')
const customDeadline = ref('')
const startedAt = ref(Date.now())
const busy = ref(false)
const error = ref('')
const locked = ref(null)
const copied = ref(false)
let lookup = 0

function queryText(name) {
  return typeof route.query[name] === 'string' ? route.query[name] : ''
}

const terms = computed(() => state.terms)
const rewardLovelace = computed(() => Math.round(Number(ada.value) * 1_000_000))
const feeLovelace = computed(() =>
  settlementFeeOwed(terms.value?.settlementFee, terms.value?.feedPolicyId, rewardLovelace.value, terms.value?.minBountyLovelace)
)
const totalLovelace = computed(() => rewardLovelace.value + feeLovelace.value)
const capLovelace = computed(() => Number(terms.value?.maxBountyLovelace ?? 0))
const floorLovelace = computed(() => Number(terms.value?.minBountyLovelace ?? 0))
const overCap = computed(() => capLovelace.value > 0 && rewardLovelace.value > capLovelace.value)
const underFloor = computed(() => floorLovelace.value > 0 && rewardLovelace.value < floorLovelace.value)

const deadline = computed(() => {
  if (deadlineChoice.value === 'custom') {
    const parsed = Date.parse(customDeadline.value)
    return Number.isNaN(parsed) ? null : parsed
  }
  return startedAt.value + DEADLINES.find((choice) => choice.id === deadlineChoice.value).days * DAY
})

const unfundableReason = computed(() => {
  if (!item.value || item.value.fundable) {
    return ''
  }
  if (item.value.optedOut) {
    return `The maintainers refuse bounties here: ${item.value.optedOutBecause}.`
  }
  return `It is already ${item.value.state}, so a bounty locked now could never pay.`
})

const blocker = computed(() => {
  if (!item.value) return 'Look up the issue you want fixed first'
  if (!item.value.fundable) return 'Choose an open issue whose project takes bounties'
  if (!(rewardLovelace.value > 0)) return 'Enter a reward'
  if (overCap.value) return `Lower the reward to at most ${formatAda(capLovelace.value)} ADA`
  if (!deadline.value || deadline.value <= Date.now()) return 'Pick a deadline in the future'
  return ''
})

const shareLink = computed(() =>
  locked.value ? new URL(router.resolve(bountyPage(locked.value.transactionId)).href, window.location.href).href : ''
)

function bountyPage(transactionId) {
  return { name: 'bounty', params: { txHash: transactionId } }
}

async function lookUp() {
  const ref = issue.value.trim()
  if (!ref) {
    return
  }
  const asked = ++lookup
  lookingUp.value = true
  lookupError.value = ''
  item.value = null
  try {
    const found = await describeWorkItem(ref)
    if (asked === lookup) item.value = found
  } catch (e) {
    if (asked === lookup) lookupError.value = reasonFor(e)
  } finally {
    if (asked === lookup) lookingUp.value = false
  }
}

watch(issue, (value) => {
  item.value = null
  lookupError.value = ''
  if (GITHUB_ISSUE.test(value.trim())) {
    lookUp()
  }
})

onMounted(() => {
  if (issue.value) {
    lookUp()
  }
})

async function logIn() {
  await router.replace({ name: 'fund', query: { issue: issue.value.trim(), ada: String(ada.value), within: deadlineChoice.value } })
  login()
}

async function lock() {
  busy.value = true
  error.value = ''
  try {
    const funded = item.value
    const choice = DEADLINES.find((option) => option.id === deadlineChoice.value)
    const needed = totalLovelace.value + NETWORK_FEE_AND_CHANGE_LOVELACE
    const fundingUtxos = await state.wallet.adapter.coins(needed)
    if (!fundingUtxos.length) {
      throw new Error(
        `This wallet cannot cover the lock: it needs about ${formatAda(needed)} ADA, counting the fee and the network fee. Add ADA to it, then try again.`
      )
    }
    const request = {
      network: state.network,
      funderAddress: state.wallet.address,
      fundingUtxos,
      ada: Number(ada.value),
      deadline: choice.days ? Date.now() + choice.days * DAY : deadline.value,
      workItem: funded.ref
    }
    const unsigned = await prepareLock(request)
    const result = await signAndSubmit(state.wallet.adapter, state.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    locked.value = { transactionId: result.transactionId, item: funded, itemId: funded.id ?? null }
    if (!funded.id) {
      learnItemId(funded.ref)
    }
    market.locked({
      transactionId: result.transactionId,
      lovelace: rewardLovelace.value,
      feedName: funded.feedName ?? funded.ref,
      subjectHex: funded.subjectHex ?? '',
      required: 'resolved',
      deadline: request.deadline,
      workItem: funded
    })
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    busy.value = false
  }
}

async function learnItemId(ref) {
  try {
    const registered = await describeWorkItem(ref)
    if (locked.value && registered?.id) {
      locked.value.itemId = registered.id
    }
  } catch (e) {
    locked.value.itemId = null
  }
}

async function copyShareLink() {
  await navigator.clipboard?.writeText(shareLink.value)
  copied.value = true
}
</script>

<template>
  <div class="mx-auto max-w-3xl px-4 py-8 sm:px-6">
    <router-link :to="{ name: 'home' }" class="text-sm text-blue-700 hover:underline">← Back</router-link>
    <h1 class="mt-4 text-3xl font-bold tracking-tight text-slate-900">Fund an issue</h1>
    <p class="mt-2 text-slate-600">
      Lock ADA on a public GitHub issue. It goes to whoever's merged pull request closes the issue, or back to you after
      your deadline.
    </p>

    <section v-if="locked" class="locked mt-8 rounded-xl border border-emerald-200 bg-emerald-50 p-6">
      <h2 class="text-xl font-semibold text-slate-900">Your bounty is locked</h2>
      <p class="mt-2 text-slate-700">
        {{ locked.item.title }} now carries {{ formatAda(rewardLovelace) }} ADA. It shows on the board once the
        transaction settles, usually within a minute. Share it with people who could fix it:
      </p>
      <div class="mt-4 flex flex-wrap items-center gap-2">
        <code class="share-link min-w-0 flex-1 break-all rounded-lg bg-white px-3 py-2 font-mono text-sm text-slate-700">{{ shareLink }}</code>
        <va-button class="copy-link" preset="secondary" @click="copyShareLink">{{ copied ? 'Copied' : 'Copy link' }}</va-button>
      </div>
      <p class="mt-4 flex flex-wrap gap-4">
        <router-link :to="bountyPage(locked.transactionId)" class="font-medium text-blue-700 hover:underline">
          Open its page
        </router-link>
        <a :href="explorerUrl(state.network, locked.transactionId)" target="_blank" rel="noreferrer"
           class="text-blue-700 hover:underline">See the transaction ↗</a>
      </p>
      <div v-if="locked.itemId" class="badge mt-6 border-t border-emerald-200 pt-4">
        <p class="text-slate-700">
          Paste this badge into the issue, so whoever reads it sees the reward. It reads from the chain, so it changes by
          itself once the bounty is paid or expires.
        </p>
        <badge-snippet class="mt-3" :item-id="locked.itemId" :network="state.network" :page-url="shareLink" />
      </div>
    </section>

    <div v-else class="mt-8 space-y-6">
      <section class="issue rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <h2 class="flex items-center gap-3 text-lg font-semibold text-slate-900">
          <span class="inline-flex h-7 w-7 items-center justify-center rounded-full bg-slate-900 text-sm text-white">1</span>
          The issue
        </h2>
        <div class="mt-4 flex flex-wrap items-start gap-2">
          <div class="min-w-0 flex-1">
            <va-input v-model="issue" class="issue-url stretch" label="Public GitHub issue"
                      placeholder="https://github.com/owner/repo/issues/42" @keyup.enter="lookUp" />
          </div>
          <va-button class="look-up" preset="secondary" :loading="lookingUp" @click="lookUp">Look up</va-button>
        </div>
        <va-alert v-if="lookupError" color="danger" border="left" class="problem mt-3 break-all">{{ lookupError }}</va-alert>
        <div v-if="item" class="preview mt-4 rounded-lg border border-slate-200 bg-slate-50 p-4">
          <a :href="item.url" target="_blank" rel="noreferrer" class="font-medium text-blue-700 hover:underline">{{ item.title }}</a>
          <p class="mt-1 text-sm text-slate-500">{{ itemLabel(item.ref) }} · {{ item.state }}</p>
        </div>
        <va-alert v-if="unfundableReason" color="warning" border="left" class="unfundable mt-3">{{ unfundableReason }}</va-alert>
        <p class="disclosure mt-4 text-sm text-slate-600">
          The project's maintainers decide what is accepted, including their own work, and have not necessarily agreed
          to this bounty.
        </p>
      </section>

      <section class="reward rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <h2 class="flex items-center gap-3 text-lg font-semibold text-slate-900">
          <span class="inline-flex h-7 w-7 items-center justify-center rounded-full bg-slate-900 text-sm text-white">2</span>
          The reward
        </h2>
        <div class="mt-4 flex flex-wrap items-center gap-2">
          <va-input v-model="ada" class="ada w-36" type="number" label="Reward in ADA" />
          <button v-for="amount in REWARDS" :key="amount" type="button"
                  class="preset rounded-full border px-3 py-1 text-sm transition"
                  :class="Number(ada) === amount ? 'border-blue-600 bg-blue-50 text-blue-700' : 'border-slate-300 text-slate-600 hover:border-slate-400'"
                  @click="ada = amount">{{ amount }} ADA</button>
        </div>
        <va-alert v-if="overCap" color="danger" border="left" class="over-cap mt-3">
          A bounty on {{ state.network }} can hold at most {{ formatAda(capLovelace) }} ADA while the platform is new.
        </va-alert>
        <va-alert v-if="underFloor" color="warning" border="left" class="under-floor mt-3">
          The oracle only attests for bounties of at least {{ formatAda(floorLovelace) }} ADA. A smaller reward can
          still be locked, but nothing will pay it out, and it comes back only at the deadline.
        </va-alert>
      </section>

      <section class="deadline rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <h2 class="flex items-center gap-3 text-lg font-semibold text-slate-900">
          <span class="inline-flex h-7 w-7 items-center justify-center rounded-full bg-slate-900 text-sm text-white">3</span>
          The deadline
        </h2>
        <div class="mt-4 flex flex-wrap gap-2">
          <button v-for="choice in DEADLINES" :key="choice.id" type="button"
                  class="preset rounded-full border px-3 py-1 text-sm transition"
                  :class="deadlineChoice === choice.id ? 'border-blue-600 bg-blue-50 text-blue-700' : 'border-slate-300 text-slate-600 hover:border-slate-400'"
                  @click="deadlineChoice = choice.id">{{ choice.label }}</button>
        </div>
        <va-input v-if="deadlineChoice === 'custom'" v-model="customDeadline" class="custom-deadline mt-4" type="datetime-local"
                  label="Deadline" />
        <p v-if="deadline" class="until mt-3 text-sm text-slate-600">
          If nobody's pull request is merged by {{ dateOf(deadline) }}, you can take the reward back.
        </p>
      </section>

      <section class="review rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <h2 class="flex items-center gap-3 text-lg font-semibold text-slate-900">
          <span class="inline-flex h-7 w-7 items-center justify-center rounded-full bg-slate-900 text-sm text-white">4</span>
          Review and lock
        </h2>
        <dl class="summary mt-4 space-y-2">
          <div class="flex justify-between gap-4">
            <dt class="text-slate-600">Reward, paid to the solver</dt>
            <dd class="tabular-nums text-slate-900">{{ formatAda(rewardLovelace) }} ADA</dd>
          </div>
          <div v-if="feeLovelace" class="fee flex justify-between gap-4">
            <dt class="text-slate-600">Settlement fee, paid now to the oracle</dt>
            <dd class="tabular-nums text-slate-900">{{ formatAda(feeLovelace) }} ADA</dd>
          </div>
          <div class="total flex justify-between gap-4 border-t border-slate-200 pt-2 font-semibold">
            <dt class="text-slate-900">From your wallet</dt>
            <dd class="tabular-nums text-slate-900">{{ formatAda(totalLovelace) }} ADA + network fee</dd>
          </div>
        </dl>
        <p v-if="feeLovelace" class="fee-note mt-3 text-sm text-slate-500">
          The fee pays the oracle to record the result and submit the payout, so the solver is paid in full without
          touching Cardano. It is kept whether or not the bounty is claimed.
        </p>
        <va-alert v-if="state.termsError" color="warning" border="left" class="terms mt-3">
          The oracle's terms could not be read, so the fee is not shown: {{ state.termsError }}
        </va-alert>

        <div class="action mt-6">
          <p v-if="blocker" class="blocker text-sm text-slate-500">{{ blocker }}.</p>
          <va-button v-else-if="!isAuthenticated" class="log-in" size="large" @click="logIn">Log in to fund</va-button>
          <div v-else class="space-y-4">
            <wallet-connect>Connect the wallet to fund it from, set to {{ state.network }}.</wallet-connect>
            <va-button v-if="state.wallet" class="go" size="large" :loading="busy" @click="lock">
              Lock {{ formatAda(rewardLovelace) }} ADA
            </va-button>
          </div>
        </div>
        <va-alert v-if="error" color="danger" border="left" class="problem mt-3 break-all">{{ error }}</va-alert>
      </section>
    </div>
  </div>
</template>
