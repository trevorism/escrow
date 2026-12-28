<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { prepareLock, fetchFeeds, signAndSubmit, reasonFor, explorerUrl, adaOf, settlementFeeOwed } from '../bounties'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' }
})

const emit = defineEmits(['locked'])

const ada = ref(50)
const feedPolicyId = ref('')
const feedName = ref('')
const subjectHex = ref('')
const required = ref('pass')
const deadlineLocal = ref('')

const feeds = ref([])
const chosenFeed = ref(null)
const directoryProblem = ref('')
const minBountyLovelace = ref(0)
const settlementFee = ref(null)

const feeOwedLovelace = computed(() =>
  settlementFeeOwed(settlementFee.value, feedPolicyId.value.trim(), Number(ada.value) * 1_000_000, minBountyLovelace.value)
)

const rewardTooSmallToAttest = computed(() => {
  const floor = Number(minBountyLovelace.value)
  return floor > 0 && Number(ada.value) * 1_000_000 < floor
})

const editingFeedByHand = ref(false)
const feedFieldsVisible = computed(() => editingFeedByHand.value || !chosenFeed.value)

function shorten(value) {
  return value && value.length > 16 ? `${value.slice(0, 8)}…${value.slice(-6)}` : value
}

function humanDuration(millis) {
  const minutes = Math.round(millis / 60000)
  if (minutes < 60) {
    return `${minutes} minutes`
  }
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return rest ? `${hours}h ${rest}m` : `${hours}h`
}

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

async function loadFeeds() {
  feeds.value = []
  chosenFeed.value = null
  directoryProblem.value = ''
  minBountyLovelace.value = 0
  settlementFee.value = null
  try {
    const directory = await fetchFeeds(props.network)
    feeds.value = directory.feeds ?? []
    directoryProblem.value = directory.problem ?? ''
    minBountyLovelace.value = directory.minBountyLovelace ?? 0
    settlementFee.value = directory.settlementFee ?? null
  } catch (e) {
    directoryProblem.value = reasonFor(e)
  }
}

function feedLabel(feed, asOf = Date.now()) {
  if (!feed) {
    return ''
  }
  if (!feed.observedAt) {
    return `${feed.feedName} — never attested`
  }
  return `${feed.feedName} — suite last ran ${humanDuration(Math.max(0, asOf - Number(feed.observedAt)))} ago`
}

function chooseFeed(feed) {
  if (!feed) {
    return
  }
  feedPolicyId.value = feed.feedPolicyId ?? ''
  feedName.value = feed.feedName ?? ''
  subjectHex.value = feed.subjectHex ?? ''
  editingFeedByHand.value = false
}

watch(chosenFeed, chooseFeed)
watch(() => props.network, loadFeeds)
onMounted(loadFeeds)

function millisOf(localDateTime) {
  const parsed = Date.parse(localDateTime)
  if (Number.isNaN(parsed)) {
    throw new Error('Pick a deadline; after it passes only the funder can take the reward back')
  }
  return parsed
}

async function lock() {
  busy.value = true
  error.value = ''
  transactionId.value = ''
  try {
    const request = {
      network: props.network,
      funderAddress: props.address,
      ada: Number(ada.value),
      feedPolicyId: feedPolicyId.value.trim(),
      feedName: feedName.value.trim(),
      subjectHex: subjectHex.value.trim(),
      required: required.value.trim(),
      deadline: millisOf(deadlineLocal.value)
    }
    const unsigned = await prepareLock(request)
    const result = await signAndSubmit(props.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
    emit('locked', {
      transactionId: result.transactionId,
      lovelace: Math.round(request.ada * 1_000_000),
      feedName: request.feedName,
      subjectHex: request.subjectHex,
      required: request.required,
      deadline: request.deadline
    })
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <va-card class="panel">
    <va-card-title>Lock a bounty</va-card-title>
    <va-card-content>
      <va-input v-model="ada" type="number" label="Reward (ADA)" />

      <va-select
        v-if="feeds.length"
        v-model="chosenFeed"
        :options="feeds"
        :text-by="feedLabel"
        track-by="feedPolicyId"
        label="Feed the oracle publishes"
        placeholder="pick one, or fill the fields below yourself"
        clearable
      />
      <va-alert v-if="directoryProblem" color="warning" border="left" class="problem">
        The oracle could not be asked which feeds it publishes, so enter one by hand: {{ directoryProblem }}
      </va-alert>

      <p v-if="!feedFieldsVisible" class="picked">
        Subject <span class="mono">{{ shorten(subjectHex) }}</span>,
        policy <span class="mono">{{ shorten(feedPolicyId) }}</span>
        <va-button class="change" size="small" preset="secondary" @click="editingFeedByHand = true">
          Change
        </va-button>
      </p>
      <template v-else>
        <va-input v-model="feedPolicyId" label="Feed policy id" placeholder="the oracle's feed token policy" />
        <va-input v-model="feedName" label="Feed" placeholder="testsuite:attest:cucumber" />
        <va-input v-model="subjectHex" label="Subject (hex)" placeholder="what is being attested to, such as a commit sha" />
      </template>

      <va-input v-model="required" label="Result that pays out" placeholder="pass" />
      <va-input v-model="deadlineLocal" type="datetime-local" label="Deadline" />
      <p class="note">
        Only a run of the suite after you lock can settle this bounty. Once one does, it stays claimable until the
        deadline, so leave enough time for the suite to run again.
      </p>

      <va-alert v-if="rewardTooSmallToAttest" color="warning" border="left" class="problem">
        This oracle only attests for bounties of at least {{ adaOf(minBountyLovelace) }} ADA. A smaller reward can
        still be locked, but nothing will publish against it, and the money comes back only at the deadline.
      </va-alert>

      <p v-if="feeOwedLovelace" class="note fee">
        Includes a settlement fee of {{ adaOf(feeOwedLovelace) }} ADA, paid now to the oracle. It publishes the
        result and submits the claim, so the contributor is paid without touching Cardano. The fee is kept whether
        or not the bounty is claimed.
      </p>

      <va-button class="go" :loading="busy" :disabled="!adapter" @click="lock">Lock and sign</va-button>

      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
      <va-alert v-if="transactionId" color="success" border="left" class="done">
        Locked.
        <a :href="explorerUrl(network, transactionId)" target="_blank" rel="noreferrer">{{ transactionId }}</a>
      </va-alert>
    </va-card-content>
  </va-card>
</template>

<style scoped>
.panel { max-width: 720px; margin: 1rem auto; }
.panel :deep(.va-input-wrapper) { margin-bottom: 0.75rem; }
.go { margin-top: 0.5rem; }
.note { margin: 0 0 0.75rem; color: #555; font-size: 0.9rem; }
.picked { margin: 0 0 0.75rem; color: #555; }
.mono { font-family: monospace; }
.change { margin-left: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
