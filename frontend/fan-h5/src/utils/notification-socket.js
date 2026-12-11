export function createNotificationSocket({
  WebSocketImpl, location, schedule, cancelSchedule, onUpdate, onNotice, onPlatformReply = () => {},
}) {
  let socket = null
  let timer = null
  let generation = 0

  function stop() {
    generation += 1
    if (timer !== null) cancelSchedule(timer)
    timer = null
    if (socket) socket.close()
    socket = null
  }

  function connect(token) {
    stop()
    if (!token) return
    const current = generation
    const protocol = location.protocol === 'https:' ? 'wss:' : 'ws:'
    const connection = new WebSocketImpl(`${protocol}//${location.host}/ws/notifications`)
    socket = connection
    connection.onopen = () => { if (current === generation) connection.send(token) }
    connection.onmessage = (event) => {
      if (current !== generation) return
      const reply = /^PLATFORM_REPLY:([1-9]\d*)$/.exec(event.data)
      if (reply) {
        onPlatformReply(reply[1])
        return
      }
      if (event.data === 'READY' || event.data === 'NOTIFICATION') {
        if (event.data === 'NOTIFICATION') onNotice()
        onUpdate()
      }
    }
    connection.onclose = (event) => {
      if (current !== generation) return
      socket = null
      if (event.code !== 1008) timer = schedule(() => {
        if (current === generation) connect(token)
      }, 5000)
    }
    connection.onerror = () => connection.close()
  }

  return { connect, stop }
}
