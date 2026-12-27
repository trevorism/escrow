<script setup>
import { adaOf } from '../bounties'

defineProps({
  bounties: { type: Array, default: () => [] },
  selected: { type: Object, default: null },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' }
})

const emit = defineEmits(['select', 'refresh'])

function isSelected(bounty, selected) {
  return selected?.utxo?.txHash === bounty.utxo.txHash && selected?.utxo?.outputIndex === bounty.utxo.outputIndex
}

function shorten(value) {
  return value && value.length > 16 ? `${value.slice(0, 8)}…${value.slice(-6)}` : value
}

function when(deadline) {
  return new Date(Number(deadline)).toLocaleString()
}
</script>

<template>
  <va-card class="panel">
    <va-card-title>
      Open bounties
      <va-button class="refresh" size="small" preset="secondary" :loading="loading" @click="emit('refresh')">
        Refresh
      </va-button>
    </va-card-title>
    <va-card-content>
      <va-alert v-if="error" color="danger" border="left" class="problem">{{ error }}</va-alert>
      <p v-else-if="loading" class="empty">Reading the escrow address…</p>
      <p v-else-if="!bounties.length" class="empty">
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
          <tr v-for="bounty in bounties" :key="`${bounty.utxo.txHash}#${bounty.utxo.outputIndex}`"
              :class="{ chosen: isSelected(bounty, selected), expired: bounty.expired }">
            <td>{{ bounty.feedName }}</td>
            <td class="mono">{{ shorten(bounty.subjectHex) }}</td>
            <td>{{ bounty.required }}</td>
            <td class="right">{{ adaOf(bounty.lovelace) }} ADA</td>
            <td>
              {{ when(bounty.deadline) }}
              <span v-if="bounty.expired" class="tag">expired</span>
            </td>
            <td>
              <va-button size="small" :preset="isSelected(bounty, selected) ? 'primary' : 'secondary'"
                         @click="emit('select', bounty)">
                {{ isSelected(bounty, selected) ? 'Selected' : 'Select' }}
              </va-button>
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
.bounties { width: 100%; border-collapse: collapse; }
.bounties th, .bounties td { text-align: left; padding: 0.4rem 0.6rem; border-bottom: 1px solid #eee; }
.right { text-align: right; }
.mono { font-family: monospace; }
.chosen { background: #f3f7ff; }
.expired { opacity: 0.7; }
.tag { margin-left: 0.4rem; font-size: 0.75rem; text-transform: uppercase; color: #a33; }
.empty { margin: 0.5rem 0; }
.problem { word-break: break-all; }
</style>
