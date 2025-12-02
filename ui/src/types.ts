export type Overview = {
  queue_length: number
  active_workers: number
  avg_latency_ms: number | null
}

export type Job = {
  id: string
  payload: string
  status: string
  workerId?: string | null
  enqueuedAt?: number | null
  startedAt?: number | null
  finishedAt?: number | null
  log?: string | null
}
