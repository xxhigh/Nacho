<script setup lang="ts">
import type { HTMLAttributes } from 'vue'
import { Primitive, type PrimitiveProps } from 'reka-ui'
import { cn } from '@/lib/utils'
import { badgeVariants, type BadgeVariants } from '.'

interface Props extends PrimitiveProps {
  variant?: BadgeVariants['variant']
  class?: HTMLAttributes['class']
}
const props = withDefaults(defineProps<Props>(), { as: 'span' })
</script>

<template>
  <Primitive data-slot="badge" :as="props.as" :as-child="props.asChild" :class="cn(badgeVariants({ variant: props.variant }), props.class)">
    <slot />
  </Primitive>
</template>
