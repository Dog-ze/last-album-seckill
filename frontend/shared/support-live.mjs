export function startSupportPolling(refresh, interval = 2500) {
  let running = false
  let stopped = false

  async function tick() {
    if (stopped || running || document.hidden) return
    running = true
    try {
      await refresh()
    } catch {
      // Keep the displayed conversation intact and retry on the next tick.
    } finally {
      running = false
    }
  }

  const timer = window.setInterval(tick, interval)
  document.addEventListener('visibilitychange', tick)

  return () => {
    stopped = true
    window.clearInterval(timer)
    document.removeEventListener('visibilitychange', tick)
  }
}

export async function readLatestSupportMessages(fetchPage, newestLoadedId, isCurrent) {
  const { data: latest } = await fetchPage()
  const items = [...latest.items]
  let page = latest
  let oldest = items.at(-1)?.id

  // Catch up page by page if more than one page arrived between refreshes.
  while (newestLoadedId != null && page.hasMore && oldest > newestLoadedId && isCurrent()) {
    const { data } = await fetchPage(oldest)
    const nextOldest = data.items.at(-1)?.id
    if (nextOldest == null || nextOldest >= oldest) break
    items.push(...data.items)
    page = data
    oldest = nextOldest
  }

  return { items, newestId: latest.items[0]?.id ?? null, hasOlder: page.hasMore }
}

export function appendSupportMessages(current, incoming) {
  const ids = new Set(current.map((message) => message.id))
  const additions = incoming.filter((message) => !ids.has(message.id))
  return additions.length
    ? [...current, ...additions].sort((first, second) => first.id - second.id)
    : current
}

export function isAtSupportBottom(list) {
  return !list || list.scrollHeight - list.clientHeight - list.scrollTop < 24
}
