import { mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { MARKET } from '../src/market'
import { routes } from '../src/router'

export * from './fixtures'

export const stubs = {
  'va-button': {
    props: ['to', 'loading', 'disabled', 'preset', 'size', 'borderColor'],
    emits: ['click'],
    template: `<button type="button" :data-to="to ? JSON.stringify(to) : null" :data-loading="loading || null"
                       :disabled="disabled" @click="$emit('click')"><slot /></button>`
  },
  'va-alert': { template: '<div class="alert"><slot /></div>' },
  'va-input': {
    props: ['modelValue', 'label', 'placeholder', 'type', 'error', 'errorMessages'],
    emits: ['update:modelValue', 'keyup'],
    template: `<label><input :value="modelValue" :data-error="error || null"
                             @input="$emit('update:modelValue', $event.target.value)" @keyup="$emit('keyup', $event)" />
               <span class="messages">{{ (errorMessages || []).join(' ') }}</span></label>`
  }
}

export async function routerAt(path, history = createMemoryHistory()) {
  const router = createRouter({ history, routes })
  await router.push(path)
  await router.isReady()
  return router
}

export async function mountWith(component, { market, path = '/', props = {}, extraStubs = {}, attachTo, history } = {}) {
  const router = await routerAt(path, history)
  const wrapper = mount(component, {
    props,
    attachTo,
    global: { plugins: [router], provide: { [MARKET]: market }, stubs: { ...stubs, ...extraStubs } }
  })
  return { wrapper, router }
}
