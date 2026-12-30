<script setup>
import { computed, ref } from 'vue'
import { checkWorkItem, explorerUrl, reasonFor } from '../bounties'

const props = defineProps({
  network: { type: String, default: 'preprod' },
  itemId: { type: String, required: true }
})

const emit = defineEmits(['checked'])

const checking = ref(false)
const error = ref('')
const outcome = ref(null)

const attested = computed(() => (outcome.value?.published ?? []).filter((tx) => tx.accepted !== false))
const paid = computed(() => outcome.value?.claimed ?? [])

const reasons = computed(() => {
  const refused = (outcome.value?.published ?? [])
    .filter((tx) => tx.accepted === false)
    .map((tx) => `The network refused the attestation ${tx.transactionId}: ${tx.message ?? 'it gave no reason'}`)
  const declined = outcome.value?.declined ?? []
  const ours = declined.filter((line) => line.startsWith(`work:${props.itemId} `))
  return [...refused, ...(ours.length ? ours : declined), ...(outcome.value?.unclaimed ?? [])]
})

const nothingYet = computed(() => outcome.value && !attested.value.length && !paid.value.length && !reasons.value.length)

async function check() {
  checking.value = true
  error.value = ''
  outcome.value = null
  try {
    outcome.value = await checkWorkItem(props.network, props.itemId)
    emit('checked', outcome.value)
  } catch (e) {
    error.value = reasonFor(e)
  } finally {
    checking.value = false
  }
}
</script>

<template>
  <section class="check rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
    <div class="flex flex-wrap items-center gap-4">
      <va-button class="check-now" :loading="checking" @click="check">Check now</va-button>
      <p class="min-w-0 flex-1 text-sm text-slate-500">
        Merged already? Ask the oracle to look right away instead of at its next hourly pass.
      </p>
    </div>
    <p v-if="checking" class="waiting mt-3 text-sm text-slate-600">
      Asking the oracle. If the pull request merged with a valid payout line, it records that on chain, waits for it
      to land, then pays out. This can take a minute or two.
    </p>
    <va-alert v-if="error" color="danger" border="left" class="problem mt-3 break-all">{{ error }}</va-alert>
    <div v-if="outcome" class="outcome mt-4 space-y-1 text-sm">
      <p v-for="tx in attested" :key="`attested-${tx.transactionId}`" class="attested break-all text-slate-700">
        Attested on chain:
        <a :href="explorerUrl(network, tx.transactionId)" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">{{ tx.transactionId }}</a>
      </p>
      <p v-for="tx in paid" :key="`paid-${tx.transactionId}`" class="paid break-all font-medium text-emerald-700">
        Paid out:
        <a :href="explorerUrl(network, tx.transactionId)" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">{{ tx.transactionId }}</a>
      </p>
      <p v-for="reason in reasons" :key="reason" class="reason break-words text-slate-600">{{ reason }}</p>
      <p v-if="nothingYet" class="reason text-slate-600">The oracle found nothing to pay yet.</p>
    </div>
  </section>
</template>
