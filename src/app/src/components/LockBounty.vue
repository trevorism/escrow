<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import {
  prepareLock, fetchFeeds, signAndSubmit, reasonFor, explorerUrl, adaOf, settlementFeeOwed, describeWorkItem
} from '../bounties'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' }
})

const emit = defineEmits(['locked'])

const ada = ref(50)
const itemRef = ref('')
const item = ref(null)
const lookingUp = ref(false)
const lookupError = ref('')
const deadlineLocal = ref('')

const oraclePolicy = ref('')
const termsProblem = ref('')
const minBountyLovelace = ref(0)
const maxBountyLovelace = ref(0)
const settlementFee = ref(null)

const busy = ref(false)
const error = ref('')
const transactionId = ref('')

const feeOwedLovelace = computed(() =>
  settlementFeeOwed(settlementFee.value, oraclePolicy.value, Number(ada.value) * 1_000_000, minBountyLovelace.value)
)

const unfundableReason = computed(() => {
  if (!item.value || item.value.fundable) {
    return ''
  }
  if (item.value.optedOut) {
    return `The maintainers refuse bounties here: ${item.value.optedOutBecause}.`
  }
  return `It is already ${item.value.state}, so a bounty locked now could never pay.`
})

const rewardOverCap = computed(() => {
  const cap = Number(maxBountyLovelace.value)
  return cap > 0 && Number(ada.value) * 1_000_000 > cap
})

const rewardTooSmallToAttest = computed(() => {
  const floor = Number(minBountyLovelace.value)
  return floor > 0 && Number(ada.value) * 1_000_000 < floor
})

async function loadTerms() {
  oraclePolicy.value = ''
  termsProblem.value = ''
  minBountyLovelace.value = 0
  maxBountyLovelace.value = 0
  settlementFee.value = null
  try {
    const directory = await fetchFeeds(props.network)
    oraclePolicy.value = directory.feedPolicyId ?? ''
    termsProblem.value = directory.problem ?? ''
    minBountyLovelace.value = directory.minBountyLovelace ?? 0
    maxBountyLovelace.value = directory.maxBountyLovelace ?? 0
    settlementFee.value = directory.settlementFee ?? null
  } catch (e) {
    termsProblem.value = reasonFor(e)
  }
}

async function lookUp() {
  lookingUp.value = true
  lookupError.value = ''
  item.value = null
  try {
    item.value = await describeWorkItem(itemRef.value.trim())
  } catch (e) {
    lookupError.value = reasonFor(e)
  } finally {
    lookingUp.value = false
  }
}

watch(itemRef, () => {
  item.value = null
  lookupError.value = ''
})

watch(() => props.network, loadTerms)
onMounted(loadTerms)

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
    if (!item.value?.fundable) {
      throw new Error('Look up an open work item that takes bounties first')
    }
    const funded = item.value
    const request = {
      network: props.network,
      funderAddress: props.address,
      ada: Number(ada.value),
      deadline: millisOf(deadlineLocal.value),
      workItem: funded.ref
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
</script>

<template>
  <va-card class="panel">
    <va-card-title>Fund a work item</va-card-title>
    <va-card-content>
      <va-input v-model="ada" type="number" label="Reward (ADA)" />

      <va-input v-model="itemRef" label="Issue" placeholder="https://github.com/owner/repo/issues/42" />
      <va-button class="look-up" size="small" preset="secondary" :loading="lookingUp" @click="lookUp">
        Look up
      </va-button>
      <va-alert v-if="lookupError" color="danger" border="left" class="problem">{{ lookupError }}</va-alert>
      <p v-if="item" class="item">
        <a :href="item.url" target="_blank" rel="noreferrer">{{ item.title }}</a>
        <span class="ref">{{ item.ref }}</span>
      </p>
      <va-alert v-if="unfundableReason" color="warning" border="left" class="problem unfundable">
        {{ unfundableReason }}
      </va-alert>
      <p class="note disclosure">
        Paid to whoever's accepted contribution resolves this. The project's maintainers decide what is accepted,
        including their own work, and have not necessarily agreed to this bounty.
      </p>
      <p class="note">
        The solver posts a signed payout claim on their pull request. Once the pull request is merged and closes
        the issue, the oracle pays the newest valid claim. If nobody is paid by the deadline, you take the reward
        back.
      </p>

      <va-input v-model="deadlineLocal" type="datetime-local" label="Deadline" />

      <va-alert v-if="termsProblem" color="warning" border="left" class="problem terms">
        The oracle's terms could not be read, so the fee and minimum reward are not shown: {{ termsProblem }}
      </va-alert>

      <va-alert v-if="rewardOverCap" color="danger" border="left" class="problem over-cap">
        A bounty on {{ network }} can hold at most {{ adaOf(maxBountyLovelace) }} ADA while the platform is new, so
        this one would be refused.
      </va-alert>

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
.look-up { margin-bottom: 0.75rem; }
.item { margin: 0 0 0.75rem; }
.item .ref { margin-left: 0.5rem; color: #777; font-size: 0.85rem; }
.disclosure { font-weight: 600; }
.problem, .done { margin-top: 0.75rem; word-break: break-all; }
</style>
