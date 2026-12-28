<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { prepareLock, fetchFeeds, signAndSubmit, reasonFor, explorerUrl, adaOf } from '../bounties'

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
const stalenessMinutes = ref(1440)

const feeds = ref([])
const chosenFeed = ref(null)
const directoryProblem = ref('')
const minBountyLovelace = ref(0)
const minPublishIntervalMillis = ref(0)

const rewardTooSmallToAttest = computed(() => {
  const floor = Number(minBountyLovelace.value)
  return floor > 0 && Number(ada.value) * 1_000_000 < floor
})

const now = ref(Date.now())
let clock = null

const claimWindowMillis = computed(() => Number(stalenessMinutes.value) * 60000)

const newestObservationAge = computed(() => {
  const observedAt = Number(chosenFeed.value?.observedAt ?? 0)
  return observedAt > 0 ? Math.max(0, now.value - observedAt) : 0
})

const windowShorterThanTheNewestAttestation = computed(
  () => newestObservationAge.value > 0 && claimWindowMillis.value <= newestObservationAge.value
)

const windowShorterThanTheOraclePublishes = computed(() => {
  const interval = Number(minPublishIntervalMillis.value)
  return (
    !windowShorterThanTheNewestAttestation.value && interval > 0 && claimWindowMillis.value <= interval
  )
})

function humanDuration(millis) {
  const minutes = Math.round(millis / 60000)
  if (minutes < 60) {
    return `${minutes} minutes`
  }
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return rest ? `${hours}h ${rest}m` : `${hours}h`
}

const observationAgeLabel = computed(() => humanDuration(newestObservationAge.value))
const minutesBetweenPublishes = computed(() => Math.round(Number(minPublishIntervalMillis.value) / 60000))

const editingFeedByHand = ref(false)
const feedFieldsVisible = computed(() => editingFeedByHand.value || !chosenFeed.value)

function shorten(value) {
  return value && value.length > 16 ? `${value.slice(0, 8)}…${value.slice(-6)}` : value
}

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

async function loadFeeds() {
  feeds.value = []
  chosenFeed.value = null
  directoryProblem.value = ''
  minBountyLovelace.value = 0
  minPublishIntervalMillis.value = 0
  try {
    const directory = await fetchFeeds(props.network)
    feeds.value = directory.feeds ?? []
    directoryProblem.value = directory.problem ?? ''
    minBountyLovelace.value = directory.minBountyLovelace ?? 0
    minPublishIntervalMillis.value = directory.minPublishIntervalMillis ?? 0
  } catch (e) {
    directoryProblem.value = reasonFor(e)
  }
}

function feedLabel(feed) {
  if (!feed) {
    return ''
  }
  if (!feed.observedAt) {
    return `${feed.feedName} — never attested`
  }
  return `${feed.feedName} — test ran ${humanDuration(Math.max(0, now.value - Number(feed.observedAt)))} ago`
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
onMounted(() => {
  loadFeeds()
  clock = setInterval(() => { now.value = Date.now() }, 30000)
})
onUnmounted(() => clearInterval(clock))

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
    const unsigned = await prepareLock({
      network: props.network,
      funderAddress: props.address,
      ada: Number(ada.value),
      feedPolicyId: feedPolicyId.value.trim(),
      feedName: feedName.value.trim(),
      subjectHex: subjectHex.value.trim(),
      required: required.value.trim(),
      deadline: millisOf(deadlineLocal.value),
      maxStaleness: Number(stalenessMinutes.value) * 60000
    })
    const result = await signAndSubmit(props.adapter, props.network, unsigned.cborHex)
    if (!result.accepted) {
      throw new Error(result.message || 'The network refused the transaction')
    }
    transactionId.value = result.transactionId
    emit('locked')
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
      <va-input v-model="stalenessMinutes" type="number" label="Attestation may be this many minutes old" />

      <va-alert v-if="rewardTooSmallToAttest" color="warning" border="left" class="problem">
        This oracle only attests for bounties of at least {{ adaOf(minBountyLovelace) }} ADA. A smaller reward can
        still be locked, but nothing will publish against it, and the money comes back only at the deadline.
      </va-alert>
      <va-alert v-if="windowShorterThanTheNewestAttestation" color="warning" border="left" class="problem">
        The newest attestation for this feed is {{ observationAgeLabel }} old, and this window is shorter than
        that, so nothing currently on chain can settle this bounty. An attestation is stamped with when the
        suite <em>ran</em>, not when it was published, so the suite has to run again and someone has to claim
        within {{ stalenessMinutes }} minutes of that run.
      </va-alert>
      <va-alert v-else-if="windowShorterThanTheOraclePublishes" color="warning" border="left" class="problem">
        This oracle republishes at most once every {{ minutesBetweenPublishes }} minutes, so an attestation can be
        that old by the time a claim is built. Allow more than {{ minutesBetweenPublishes }} minutes here, or a
        claimant will keep finding the attestation too stale to spend.
      </va-alert>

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
.picked { margin: 0 0 0.75rem; color: #555; }
.mono { font-family: monospace; }
.change { margin-left: 0.5rem; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
