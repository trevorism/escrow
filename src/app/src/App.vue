<script setup>
import { MenuBar } from '@trevorism/ui-header-bar'
import { useAuth } from '@trevorism/ui-auth'
import BountyBoard from './components/BountyBoard.vue'

const { isAuthenticated: loggedIn, loading } = useAuth()
</script>

<template>
  <menu-bar></menu-bar>
  <bounty-board v-if="loggedIn"></bounty-board>
  <va-alert v-else-if="loading" color="info" border="left" class="login-note">
    Checking your session…
  </va-alert>
  <va-alert v-else color="warning" border="left" class="login-note">
    Please log in to fund or claim a bounty.
  </va-alert>
</template>

<style scoped>
.login-note { max-width: 720px; margin: 2rem auto; }
</style>
