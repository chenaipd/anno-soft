import { onBeforeUnmount, watch } from 'vue'
import type { Ref } from 'vue'
import * as echarts from 'echarts'
import type { ECharts, EChartsOption } from 'echarts'

/**
 * ECharts 容器绑定 helper：支持 v-if/v-else 延迟挂载、option 响应式更新、ResizeObserver 自适应与卸载销毁
 */
export function useEChart(
  containerRef: Ref<HTMLElement | null>,
  optionRef: Ref<EChartsOption | null>,
) {
  let chart: ECharts | null = null
  let currentEl: HTMLElement | null = null
  let observer: ResizeObserver | null = null

  function dispose() {
    observer?.disconnect()
    observer = null
    chart?.dispose()
    chart = null
    currentEl = null
  }

  watch(
    [containerRef, optionRef],
    ([el, opt]) => {
      if (el !== currentEl) {
        dispose()
        if (el) {
          currentEl = el
          chart = echarts.init(el, undefined, { renderer: 'canvas' })
          if (typeof ResizeObserver !== 'undefined') {
            observer = new ResizeObserver(() => {
              chart?.resize()
            })
            observer.observe(el)
          }
        }
      }
      if (chart && opt) {
        chart.setOption(opt, true)
        chart.resize()
      }
    },
    { immediate: true, flush: 'post' },
  )

  onBeforeUnmount(dispose)
}
