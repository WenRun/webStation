// 时钟卡共享的走时节拍：可见时每秒广播一次，同一页面的所有时钟卡复用一个定时器。
// 后台标签页暂停广播，回到前台立即补一拍，保证长时间后台或跨过午夜后显示的是当前时间。

type ClockUpdate = (now: Date) => void

const listeners = new Set<ClockUpdate>()
let timer: ReturnType<typeof setInterval> | undefined
let watchingVisibility = false

function broadcast() {
  const now = new Date()
  for (const update of listeners) update(now)
}

function pause() {
  if (timer === undefined) return
  clearInterval(timer)
  timer = undefined
}

function ensureTimer() {
  if (timer !== undefined || listeners.size === 0) return
  timer = setInterval(() => {
    // 环境没有 document（纯测试）时不做可见性判断。
    if (typeof document === 'undefined' || !document.hidden) broadcast()
  }, 1000)
}

function onVisibilityChange() {
  if (document.hidden) {
    pause()
  } else {
    ensureTimer()
    broadcast()
  }
}

/** 订阅每秒走时，返回退订函数；新订阅者立即拿到当前时间，最后一张卡退订后停止定时器。 */
export function subscribeClock(update: ClockUpdate): () => void {
  listeners.add(update)
  if (typeof document !== 'undefined' && !watchingVisibility) {
    watchingVisibility = true
    document.addEventListener('visibilitychange', onVisibilityChange)
  }
  ensureTimer()
  update(new Date())
  return () => {
    listeners.delete(update)
    if (listeners.size === 0) pause()
  }
}
