<script setup>
import { computed, ref } from 'vue'
import { badgeMarkdown, badgeUrl } from '../bounties'

const props = defineProps({
  itemId: { type: String, required: true },
  network: { type: String, required: true },
  pageUrl: { type: String, required: true }
})

const copied = ref(false)
const image = computed(() => badgeUrl(window.location.origin, props.itemId, props.network))
const markdown = computed(() => badgeMarkdown(window.location.origin, props.itemId, props.network, props.pageUrl))

async function copy() {
  await navigator.clipboard?.writeText(markdown.value)
  copied.value = true
}
</script>

<template>
  <div class="badge-snippet">
    <img :src="image" alt="Cardano bounty badge" class="badge-preview h-5" />
    <div class="mt-2 flex flex-wrap items-center gap-2">
      <code class="markdown min-w-0 flex-1 break-all rounded-lg bg-white px-3 py-2 font-mono text-sm text-slate-700">{{ markdown }}</code>
      <va-button class="copy-badge" preset="secondary" @click="copy">{{ copied ? 'Copied' : 'Copy Markdown' }}</va-button>
    </div>
  </div>
</template>
