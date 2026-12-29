<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import {
  adaOf, canonicalContribution, checkWorkItem, claimComment, claimMessage, explorerUrl, fetchWorkResolution,
  reasonFor, utf8Hex, workItemIdOf
} from '../bounties'
import { sameUtxo } from '../pending'

const props = defineProps({
  adapter: { type: Object, default: null },
  address: { type: String, default: '' },
  network: { type: String, default: 'preprod' },
  bounty: { type: Object, default: null }
})

const emit = defineEmits(['checked'])

const itemId = computed(() => workItemIdOf(props.bounty))
const item = computed(() => props.bounty?.workItem ?? null)

const resolution = ref(null)
const resolutionError = ref('')
const contribution = ref('')

const comment = ref('')
const signing = ref(false)
const signError = ref('')
const copied = ref(false)

const checking = ref(false)
const checkError = ref('')
const outcome = ref(null)

const attested = computed(() => (outcome.value?.published ?? []).filter((tx) => tx.accepted !== false))

const reasons = computed(() => {
  const refused = (outcome.value?.published ?? [])
    .filter((tx) => tx.accepted === false)
    .map((tx) => `The network refused the attestation ${tx.transactionId}: ${tx.message ?? 'it gave no reason'}`)
  const declined = outcome.value?.declined ?? []
  const ours = declined.filter((line) => line.startsWith(`work:${itemId.value} `))
  return [...refused, ...(ours.length ? ours : declined), ...(outcome.value?.unclaimed ?? [])]
})

function when(millis) {
  return new Date(Number(millis)).toLocaleString()
}

async function readResolution() {
  if (!itemId.value) {
    return
  }
  try {
    resolution.value = await fetchWorkResolution(itemId.value)
    resolutionError.value = ''
    if (!contribution.value && resolution.value?.contribution?.url) {
      contribution.value = resolution.value.contribution.url
    }
  } catch (e) {
    resolutionError.value = reasonFor(e)
  }
}

watch(
  () => props.bounty,
  (now, before) => {
    if (sameUtxo(now?.utxo, before?.utxo)) {
      return
    }
    resolution.value = null
    resolutionError.value = ''
    contribution.value = ''
    comment.value = ''
    signError.value = ''
    outcome.value = null
    checkError.value = ''
    readResolution()
  }
)

onMounted(readResolution)

async function sign() {
  signing.value = true
  signError.value = ''
  comment.value = ''
  copied.value = false
  try {
    if (typeof props.adapter?.signData !== 'function') {
      throw new Error('This wallet cannot sign messages, so it cannot sign a payout claim')
    }
    const ref = canonicalContribution(contribution.value)
    const signed = await props.adapter.signData(utf8Hex(claimMessage(props.network, ref)))
    comment.value = claimComment({
      contribution: ref,
      network: props.network,
      address: props.address,
      signature: signed.signature,
      key: signed.key
    })
  } catch (e) {
    signError.value = reasonFor(e)
  } finally {
    signing.value = false
  }
}

async function copy() {
  await navigator.clipboard.writeText(comment.value)
  copied.value = true
}

async function check() {
  checking.value = true
  checkError.value = ''
  outcome.value = null
  try {
    outcome.value = await checkWorkItem(props.network, itemId.value)
    emit('checked', outcome.value)
    readResolution()
  } catch (e) {
    checkError.value = reasonFor(e)
  } finally {
    checking.value = false
  }
}
</script>

<template>
  <va-card v-if="bounty" class="panel">
    <va-card-title>Get paid for this work</va-card-title>
    <va-card-content>
      <p class="chosen">
        <a v-if="item" :href="item.url" target="_blank" rel="noreferrer">{{ item.title }}</a>
        <strong v-else>{{ bounty.feedName }}</strong>
        · {{ adaOf(bounty.lovelace) }} ADA · until {{ when(bounty.deadline) }}
      </p>

      <p v-if="resolution?.resolved" class="status resolved">
        Resolved by
        <a :href="resolution.contribution?.url" target="_blank" rel="noreferrer">{{ resolution.contribution?.ref }}</a>
        on {{ when(resolution.resolvedAt) }}.
      </p>
      <p v-else-if="resolution" class="status open">
        Not resolved yet: {{ resolution.unresolvedBecause }}.
      </p>
      <va-alert v-if="resolutionError" color="warning" border="left" class="problem">{{ resolutionError }}</va-alert>

      <h4>1. Sign a payout claim</h4>
      <p class="note">
        The reward goes to the wallet you sign with, {{ address }}, once the pull request that resolves this is
        merged. Only the claim posted by the pull request's author counts.
      </p>
      <va-input v-model="contribution" label="Your pull request" placeholder="https://github.com/owner/repo/pull/57" />
      <va-button class="sign" :loading="signing" :disabled="!adapter" @click="sign">Sign with this wallet</va-button>
      <va-alert v-if="signError" color="danger" border="left" class="problem">{{ signError }}</va-alert>

      <template v-if="comment">
        <p class="note">
          Post this as a comment on the pull request, from the GitHub account that opened it. Never edit it: an
          edited claim is ignored, so to change address, post a new one.
        </p>
        <pre class="comment">{{ comment }}</pre>
        <va-button class="copy" size="small" preset="secondary" @click="copy">{{ copied ? 'Copied' : 'Copy' }}</va-button>
      </template>

      <h4>2. Check now</h4>
      <p class="note">
        Once the claim is posted and the pull request is merged, ask the oracle to look. It also checks every hour.
      </p>
      <va-button class="check" :loading="checking" @click="check">Check now</va-button>
      <p v-if="checking" class="note waiting">
        Asking the oracle. If the work resolved with a valid claim, it publishes an attestation, waits for it to
        reach the chain, then pays out. That can take a minute or two.
      </p>
      <va-alert v-if="checkError" color="danger" border="left" class="problem">{{ checkError }}</va-alert>

      <div v-if="outcome" class="outcome">
        <p v-for="tx in attested" :key="`published-${tx.transactionId}`" class="published">
          Attested:
          <a :href="explorerUrl(network, tx.transactionId)" target="_blank" rel="noreferrer">{{ tx.transactionId }}</a>
        </p>
        <p v-for="tx in outcome.claimed ?? []" :key="`claimed-${tx.transactionId}`" class="claimed">
          Paid out:
          <a :href="explorerUrl(network, tx.transactionId)" target="_blank" rel="noreferrer">{{ tx.transactionId }}</a>
        </p>
        <p v-for="reason in reasons" :key="reason" class="reason">{{ reason }}</p>
        <p v-if="!attested.length && !(outcome.claimed ?? []).length && !reasons.length" class="reason">
          Nothing to do yet.
        </p>
      </div>
    </va-card-content>
  </va-card>
</template>

<style scoped>
.panel { max-width: 720px; margin: 1rem auto; }
.panel :deep(.va-input-wrapper) { margin-bottom: 0.75rem; }
.chosen { margin-bottom: 0.5rem; }
.status { margin-bottom: 1rem; }
.note { margin-bottom: 0.75rem; color: #555; font-size: 0.9rem; word-break: break-all; }
h4 { margin: 1rem 0 0.5rem; }
.comment { background: #f6f6f6; padding: 0.75rem; white-space: pre-wrap; word-break: break-all; font-size: 0.8rem; }
.sign, .check { margin-top: 0.25rem; }
.copy { margin-top: 0.25rem; }
.outcome { margin-top: 0.75rem; }
.outcome p { margin: 0.25rem 0; word-break: break-all; }
.problem { margin-top: 0.75rem; word-break: break-all; }
</style>
