<script setup>
import { computed, ref, watch } from 'vue'
import { useMarket } from '../market'
import { itemLabel, payoutAddressProblem, payoutLine, pullRequestLines } from '../bounties'
import WalletConnect from './WalletConnect.vue'

const props = defineProps({
  item: { type: Object, required: true },
  network: { type: String, default: 'preprod' }
})

const market = useMarket()
const address = ref(market.state.wallet?.address ?? '')
const touched = ref(Boolean(address.value))
const pickingWallet = ref(false)
const copied = ref('')

const problem = computed(() => payoutAddressProblem(address.value, props.network))
const lines = computed(() => pullRequestLines(props.item, address.value.trim()))
const line = computed(() => payoutLine(address.value.trim()))
const repository = computed(() => itemLabel(props.item.ref).split('#')[0])
const walletAddress = computed(() => market.state.wallet?.address ?? '')

watch(address, () => {
  touched.value = true
  copied.value = ''
})

watch(walletAddress, (connected) => {
  if (connected && !address.value) {
    address.value = connected
  }
})

function useWallet(wallet) {
  address.value = wallet.address
  pickingWallet.value = false
}

async function copy(text, what) {
  await navigator.clipboard?.writeText(text)
  copied.value = what
}
</script>

<template>
  <section class="solve rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
    <h2 class="text-xl font-semibold text-slate-900">Solve this and get paid</h2>
    <p class="mt-1 text-slate-600">No sign-up, no fees, nothing to sign. Anyone can take it on.</p>

    <ol class="mt-6 space-y-6">
      <li class="flex gap-4">
        <span class="step inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-slate-900 text-sm font-semibold text-white">1</span>
        <div>
          <h3 class="font-semibold text-slate-900">Fix it in a pull request</h3>
          <p class="mt-1 text-slate-600">
            Open a pull request to {{ repository }} that resolves
            <a :href="item.url" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">{{ itemLabel(item.ref) }}</a>.
          </p>
        </div>
      </li>

      <li class="flex gap-4">
        <span class="step inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-slate-900 text-sm font-semibold text-white">2</span>
        <div class="min-w-0 flex-1">
          <h3 class="font-semibold text-slate-900">Name your payout address in its description</h3>
          <div class="mt-3 flex flex-wrap items-start gap-2">
            <div class="min-w-0 flex-1">
              <va-input v-model="address" class="payout-address stretch" label="Your Cardano address"
                        :placeholder="network === 'mainnet' ? 'addr1…' : 'addr_test1…'"
                        :error="touched && Boolean(problem)" :error-messages="touched && problem ? [problem] : []" />
            </div>
            <va-button v-if="walletAddress && address !== walletAddress" class="use-wallet" preset="secondary"
                       @click="useWallet(market.state.wallet)">
              Use my wallet
            </va-button>
            <va-button v-else-if="!walletAddress" class="fill-from-wallet" preset="secondary"
                       @click="pickingWallet = !pickingWallet">
              Fill from my wallet
            </va-button>
          </div>
          <wallet-connect v-if="pickingWallet && !walletAddress" class="mt-3" @connected="useWallet">
            Pick the wallet you want to be paid in.
          </wallet-connect>

          <div v-if="!problem" class="ready mt-4">
            <p class="text-slate-600">Paste these lines into the pull request's description:</p>
            <pre class="lines mt-2 whitespace-pre-wrap break-all rounded-lg bg-slate-900 p-4 font-mono text-sm text-slate-100">{{ lines }}</pre>
            <div class="mt-2 flex flex-wrap gap-2">
              <va-button class="copy-lines" size="small" @click="copy(lines, 'lines')">
                {{ copied === 'lines' ? 'Copied' : 'Copy these lines' }}
              </va-button>
              <va-button class="copy-line" size="small" preset="secondary" @click="copy(line, 'line')">
                {{ copied === 'line' ? 'Copied' : 'Copy only the payout line' }}
              </va-button>
            </div>
            <p class="mt-3 text-sm text-slate-500">
              Already opened it? Add the payout line to its description, or post it as a comment. Only lines written by
              the pull request's author count. A line someone else edits stops counting, and a comment outranks the
              description.
            </p>
          </div>
        </div>
      </li>

      <li class="flex gap-4">
        <span class="step inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-slate-900 text-sm font-semibold text-white">3</span>
        <div>
          <h3 class="font-semibold text-slate-900">Get paid when it is merged</h3>
          <p class="mt-1 text-slate-600">
            Once a maintainer merges it and the issue closes, the Trevorism oracle records that on chain and the
            contract pays your address in full, within the hour. Press "Check now" below to have it look right away.
          </p>
        </div>
      </li>
    </ol>
  </section>
</template>
