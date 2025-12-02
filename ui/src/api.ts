import type { Job, Overview } from './types'

const API_BASE = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080/api'

export async function fetchOverview(): Promise<Overview> {
  const res = await fetch(`${API_BASE}/overview`)
  if (!res.ok) throw new Error('failed')
  return res.json()
}

export async function fetchJobs(limit = 50): Promise<Job[]> {
  const res = await fetch(`${API_BASE}/jobs?limit=${limit}`)
  if (!res.ok) throw new Error('failed')
  const data = await res.json()
  return data.items as Job[]
}

export async function submitJob(payload: string): Promise<{ job_id: string }> {
  const res = await fetch(`${API_BASE}/jobs`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ payload }),
  })
  if (!res.ok) throw new Error('failed')
  return res.json()
}
