export function createNoticeTimer({ show, schedule, cancel }) {
  let timer = null
  function dismiss() {
    if (timer !== null) cancel(timer)
    timer = null
    show(false)
  }
  function notify() {
    dismiss()
    show(true)
    timer = schedule(() => { timer = null; show(false) }, 5000)
  }
  return { notify, dismiss }
}
