<script setup lang="ts">
import type { HTMLAttributes } from 'vue'
import { cn } from '@/lib/utils'
defineProps<{ class?: HTMLAttributes['class'] }>()
</script>
<template><div data-slot="card-footer" :class="cn('flex items-center border-t p-4', $props.class)"><slot /></div></template>
