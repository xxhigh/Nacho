import { createApp, h, nextTick, ref } from 'vue'
import ContentBlock from '../../src/components/ContentBlock.vue'
import type { Block } from '../../src/types'
import '../../src/style.css'

const blocks = ref<Array<{ id: string; block: Block }>>([])
createApp({ setup: () => () => h('main', blocks.value.map(item =>
  h('section', { 'data-block-id': item.id }, [h(ContentBlock, { block: item.block })]),
)) }).mount('#fixture')

declare global {
  interface Window {
    renderContentBlocks: (items: Array<{ id: string; block: Block }>) => Promise<void>
  }
}
window.renderContentBlocks = async items => {
  blocks.value = items
  await nextTick()
  await nextTick()
}
