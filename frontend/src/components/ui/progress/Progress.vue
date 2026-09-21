<script setup lang="ts">
import type { HTMLAttributes } from 'vue'
import { ProgressIndicator, ProgressRoot } from 'reka-ui'
import { cn } from '@/lib/utils'

const props = withDefaults(defineProps<{ modelValue?: number; max?: number; class?: HTMLAttributes['class'] }>(), {
  modelValue: 0,
  max: 100,
})
</script>

<template>
  <ProgressRoot data-slot="progress" :model-value="props.modelValue" :max="props.max" :class="cn('relative h-1 w-full overflow-hidden rounded-none bg-muted', props.class)">
    <ProgressIndicator data-slot="progress-indicator" class="h-full w-full flex-1 bg-primary transition-transform" :style="{ transform: `translateX(-${100 - Math.min(100, Math.max(0, props.modelValue / props.max * 100))}%)` }" />
  </ProgressRoot>
</template>
