<script setup>
import { computed } from 'vue'
import { useMarket } from '../market'
import { formatAda } from '../bounties'
import BountyList from '../components/BountyList.vue'

const FAUCET = 'https://docs.cardano.org/cardano-testnets/tools/faucet'
const REMINDER_ACCOUNT = 'https://github.com/trevorism-bounties'

const market = useMarket()
const state = market.state

const open = computed(() => state.bounties.filter((bounty) => !bounty.expired))
const waitingLovelace = computed(() => open.value.reduce((sum, bounty) => sum + Number(bounty.lovelace ?? 0), 0))
const testnet = computed(() => state.network !== 'mainnet')
const exampleAddress = computed(() => (testnet.value ? 'addr_test1qz8x9tpm4w…' : 'addr1qx2fxv2umyht…'))

const feeRule = computed(() => {
  const fee = state.terms?.settlementFee
  if (!fee) {
    return 'a small settlement fee'
  }
  const percent = Number(fee.marginBasisPoints) / 100
  return `a settlement fee of ${formatAda(fee.costLovelace)} ADA plus ${percent}% of the reward, at least ${formatAda(fee.minimumLovelace)} ADA`
})
</script>

<template>
  <div>
    <section class="hero border-b border-slate-200 bg-white">
      <div class="mx-auto grid max-w-5xl items-center gap-10 px-4 py-14 sm:px-6 sm:py-20 lg:grid-cols-[3fr_2fr]">
        <div>
          <p class="text-sm font-semibold uppercase tracking-wide text-emerald-700">Open source bounties on Cardano</p>
          <h1 class="mt-3 max-w-3xl text-4xl font-bold tracking-tight text-slate-900 sm:text-5xl">
            Put a bounty on any GitHub issue
          </h1>
          <p class="lede mt-5 max-w-2xl text-lg text-slate-600">
            Lock ADA against a public issue. When a pull request that closes it is merged, its author is paid
            automatically. Until then the money sits in a smart contract, not with us.
          </p>
          <div class="mt-8 flex flex-wrap gap-3">
            <va-button class="fund-cta" size="large" :to="{ name: 'fund' }">Fund an issue</va-button>
            <va-button class="work-cta" size="large" preset="secondary" border-color="primary" :to="{ name: 'bounties' }">
              Find paid work
            </va-button>
          </div>
          <p v-if="state.loaded" class="stats mt-6 text-sm text-slate-500">
            {{ open.length }} open {{ open.length === 1 ? 'bounty' : 'bounties' }} ·
            {{ formatAda(waitingLovelace) }} ADA waiting to be earned
          </p>
          <p v-if="testnet" class="testnet mt-2 text-sm text-slate-500">
            Running on Cardano's {{ state.network }} testnet. Test ADA is free from the
            <a :href="FAUCET" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">faucet</a>.
          </p>
        </div>
        <figure class="example hidden lg:block">
          <div class="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-lg">
            <p class="border-b border-slate-200 bg-slate-50 px-4 py-2 text-xs font-medium text-slate-500">
              Pull request description
            </p>
            <div class="space-y-1 p-4 font-mono text-sm text-slate-700">
              <p>Explains how opt-out files are parsed.</p>
              <p class="pt-3">Closes trevorism/docket#5</p>
              <p class="-mx-2 rounded bg-emerald-50 px-2 py-1 text-emerald-800">payout: {{ exampleAddress }}</p>
            </div>
          </div>
          <figcaption class="mt-3 text-center text-sm text-slate-500">
            The only extra line a solver writes to be paid.
          </figcaption>
        </figure>
      </div>
    </section>

    <section class="how mx-auto max-w-5xl px-4 py-12 sm:px-6">
      <h2 class="text-2xl font-semibold text-slate-900">How it works</h2>
      <ol class="mt-6 grid gap-4 md:grid-cols-3">
        <li class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <span class="inline-flex h-8 w-8 items-center justify-center rounded-full bg-emerald-100 font-semibold text-emerald-800">1</span>
          <h3 class="mt-3 font-semibold text-slate-900">Fund</h3>
          <p class="mt-1 text-slate-600">
            Paste a public GitHub issue, choose a reward and a deadline, and sign with your Cardano wallet. The ADA is
            locked in a smart contract.
          </p>
        </li>
        <li class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <span class="inline-flex h-8 w-8 items-center justify-center rounded-full bg-emerald-100 font-semibold text-emerald-800">2</span>
          <h3 class="mt-3 font-semibold text-slate-900">Solve</h3>
          <p class="mt-1 text-slate-600">
            Anyone can take it on: open a pull request that closes the issue, with one extra line naming your Cardano
            address.
          </p>
        </li>
        <li class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <span class="inline-flex h-8 w-8 items-center justify-center rounded-full bg-emerald-100 font-semibold text-emerald-800">3</span>
          <h3 class="mt-3 font-semibold text-slate-900">Get paid</h3>
          <p class="mt-1 text-slate-600">
            When the maintainers merge it, the Trevorism oracle records that on chain and the contract pays the author.
            Unsolved by the deadline? The funder takes the ADA back.
          </p>
        </li>
      </ol>
    </section>

    <div id="bounties" class="mx-auto max-w-5xl px-4 sm:px-6">
      <bounty-list :bounties="state.bounties" :pending="state.pending" :closed="state.closed" :now="state.now"
                   :network="state.network" :loaded="state.loaded" :loading="state.loading" :error="state.error"
                   @refresh="market.load()" />
    </div>

    <section class="roles mx-auto grid max-w-5xl gap-4 px-4 py-12 sm:px-6 md:grid-cols-3">
      <article class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <h3 class="font-semibold text-slate-900">Want something fixed?</h3>
        <p class="mt-1 text-slate-600">
          Fund the issue and set a deadline. If nobody's pull request is merged in time, the reward comes back to you;
          only the settlement fee is kept.
        </p>
        <router-link :to="{ name: 'fund' }" class="mt-3 inline-block font-medium text-blue-700 hover:underline">
          Fund an issue →
        </router-link>
      </article>
      <article class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <h3 class="font-semibold text-slate-900">Want to get paid for code?</h3>
        <p class="mt-1 text-slate-600">
          No sign-up, no fees, nothing to sign. Fix an open issue above and name your address in the pull request; the
          reward arrives in full when it is merged.
        </p>
        <router-link :to="{ name: 'bounties' }" class="mt-3 inline-block font-medium text-blue-700 hover:underline">
          Browse bounties →
        </router-link>
      </article>
      <article class="maintainers rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <h3 class="font-semibold text-slate-900">Maintain a project?</h3>
        <p class="mt-1 text-slate-600">
          There is nothing to install and nothing to do: your merge decides who is paid. To refuse bounties, commit
          <code class="rounded bg-slate-100 px-1 font-mono text-sm">.github/trevorism-bounties.yml</code> reading
          <code class="rounded bg-slate-100 px-1 font-mono text-sm">bounties: closed</code>, or label an issue
          <code class="rounded bg-slate-100 px-1 font-mono text-sm">no-bounty</code>.
        </p>
      </article>
    </section>

    <section class="faq mx-auto max-w-5xl px-4 sm:px-6">
      <h2 class="text-2xl font-semibold text-slate-900">Questions</h2>
      <div class="mt-4 max-w-3xl divide-y divide-slate-200 rounded-xl border border-slate-200 bg-white">
        <details class="group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">Who decides that an issue is solved?</summary>
          <p class="mt-2 text-slate-600">
            The project's maintainers, by merging a pull request that closes it. They have not necessarily agreed to
            the bounty, and their own work counts too, so fund projects whose judgement you trust.
          </p>
        </details>
        <details class="group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">Where is the money while it waits?</summary>
          <p class="mt-2 text-slate-600">
            In a Cardano smart contract, whose address is at the bottom of this page. Trevorism never holds it. The
            contract releases it only to the author an oracle attestation names, or back to the funder once the
            deadline passes.
          </p>
        </details>
        <details class="group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">What does Trevorism do?</summary>
          <p class="mt-2 text-slate-600">
            It runs the oracle. It watches GitHub, checks who wrote the payout line, records the result on chain, and
            submits the payout transaction so the solver pays nothing.
          </p>
        </details>
        <details class="cost group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">What does it cost?</summary>
          <p class="mt-2 text-slate-600">
            Funders pay the reward, {{ feeRule }}, and the network fee. Solvers pay nothing; the reward arrives in
            full.
          </p>
        </details>
        <details class="group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">What if more than one pull request fixes it?</summary>
          <p class="mt-2 text-slate-600">
            The one whose merge closes the issue is paid. Its author names their address in its description or in a
            comment, and if they write more than one payout line, the newest comment counts.
          </p>
        </details>
        <details class="reminder group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">What if the solver forgets the payout line?</summary>
          <p class="mt-2 text-slate-600">
            The GitHub account
            <a :href="REMINDER_ACCOUNT" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">trevorism-bounties</a>
            posts one comment on the merged pull request, naming each bounty waiting on it and the line to add. It
            comments only where a bounty is waiting, never twice, and never in a project that refuses bounties. The
            bounty pays as soon as the author posts a valid line before its deadline.
          </p>
        </details>
        <details v-if="testnet" class="group p-4">
          <summary class="cursor-pointer font-medium text-slate-900">Is this real money?</summary>
          <p class="mt-2 text-slate-600">
            Not yet. The board runs on Cardano's {{ state.network }} testnet, where test ADA is free from the
            <a :href="FAUCET" target="_blank" rel="noreferrer" class="text-blue-700 hover:underline">faucet</a>.
          </p>
        </details>
      </div>
    </section>
  </div>
</template>
