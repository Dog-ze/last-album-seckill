function newMessageId() {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  return Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
}

export function createSupportSender() {
  const pending = new Map()

  function prepare(conversationId, content) {
    const previous = pending.get(conversationId)
    if (previous?.content === content) return previous

    const attempt = { conversationId, content, clientMessageId: newMessageId() }
    pending.set(conversationId, attempt)
    return attempt
  }

  function confirm(attempt) {
    if (pending.get(attempt.conversationId) === attempt) {
      pending.delete(attempt.conversationId)
    }
  }

  return { prepare, confirm }
}
