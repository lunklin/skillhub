function configuredZone() {
  const value = import.meta.env.VITE_GOVERNANCE_TIME_ZONE?.trim() || 'UTC'
  try {
    return new Intl.DateTimeFormat('en', { timeZone: value }).resolvedOptions().timeZone ?? 'UTC'
  } catch {
    return 'UTC'
  }
}

export const governanceTimeZone = configuredZone()

export function runWallTime(instant: string, timeZone = governanceTimeZone) {
  const date = new Date(instant)
  if (!Number.isFinite(date.valueOf())) return undefined
  const parts = new Intl.DateTimeFormat('en', {
    timeZone, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
  }).formatToParts(date)
  const get = (type: Intl.DateTimeFormatPartTypes) => parts.find(part => part.type === type)?.value
  return `${get('year')}-${get('month')}-${get('day')}T${get('hour')}:${get('minute')}:${get('second')}`
}

export function runUtcInstant(wallTime: string, timeZone = governanceTimeZone) {
  if (!/^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d)?$/.test(wallTime)) return undefined
  const seconds = wallTime.length === 16 ? wallTime + ':00' : wallTime
  const wall = Date.parse(seconds + 'Z')
  if (!Number.isFinite(wall)) return undefined

  // Offsets on each side of the requested wall time cover daylight-saving transitions.
  // A missing or ambiguous local time must be corrected before submitting a period.
  const candidates = new Set<string>()
  for (const day of [-1, 0, 1]) {
    const sample = wall + day * 86_400_000
    const observed = runWallTime(new Date(sample).toISOString(), timeZone)
    const offset = Date.parse(observed + 'Z') - sample
    if (!Number.isFinite(offset)) continue
    const candidate = new Date(wall - offset).toISOString()
    if (runWallTime(candidate, timeZone) === seconds) candidates.add(candidate)
  }
  return candidates.size === 1 ? candidates.values().next().value : undefined
}

export function formatRunTime(instant: string, locale: string | undefined) {
  const date = new Date(instant)
  if (!Number.isFinite(date.valueOf())) return instant
  return new Intl.DateTimeFormat(locale, {
    timeZone: governanceTimeZone, dateStyle: 'medium', timeStyle: 'medium',
  }).format(date)
}
