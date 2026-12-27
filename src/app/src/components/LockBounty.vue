<script setup>
import { onMounted, ref, watch } from 'vue'
import { prepareLock, fetchFeeds, signAndSubmit, reasonFor, explorerUrl } from '../bounties'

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
const stalenessMinutes = ref(60)

const feeds = ref([])
const chosenFeed = ref(null)
const directoryProblem = ref('')

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

async function loadFeeds() {
  feeds.value = []
  chosenFeed.value = null
  directoryProblem.value = ''
  try {
    const directory = await fetchFeeds(props.network)
    feeds.value = directory.feeds ?? []
    directoryProblem.value = directory.problem ?? ''
  } catch (e) {
    directoryProblem.value = reasonFor(e)
  }
}

function feedLabel(feed) {
  if (!feed) {
    return ''
  }
  const seen = feed.observedAt ? new Date(feed.observedAt).toLocaleString() : 'never'
  return `${feed.feedName} — last attested ${seen}`
}

function chooseFeed(feed) {
  if (!feed) {
    return
  }
  feedPolicyId.value = feed.feedPolicyId ?? ''
  feedName.value = feed.feedName ?? ''
  subjectHex.value = feed.subjectHex ?? ''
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

      <va-input v-model="feedPolicyId" label="Feed policy id" placeholder="the oracle's feed token policy" />
      <va-input v-model="feedName" label="Feed" placeholder="testsuite:attest:cucumber" />
      <va-input v-model="subjectHex" label="Subject (hex)" placeholder="what is being attested to, such as a commit sha" />
      <va-input v-model="required" label="Result that pays out" placeholder="pass" />
      <va-input v-model="deadlineLocal" type="datetime-local" label="Deadline" />
      <va-input v-model="stalenessMinutes" type="number" label="Attestation may be this many minutes old" />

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
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
