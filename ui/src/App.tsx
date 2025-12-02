import { useEffect, useMemo, useState } from 'react'
import './App.css'
import { fetchOverview, fetchJobs, submitJob } from './api'
import type { Job, Overview } from './types'

function App() {
  const [overview, setOverview] = useState<Overview | null>(null)
  const [jobs, setJobs] = useState<Job[]>([])
  const [loading, setLoading] = useState(false)
  const [payload, setPayload] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [info, setInfo] = useState<string | null>(null)

  const refresh = async () => {
    setLoading(true)
    setError(null)
    try {
      const [ov, j] = await Promise.all([fetchOverview(), fetchJobs(50)])
      setOverview(ov)
      setJobs(j)
    } catch (e) {
      setError('データ取得に失敗しました')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    refresh()
    const id = setInterval(refresh, 8000)
    return () => clearInterval(id)
  }, [])

  const handleSubmit = async () => {
    setError(null)
    setInfo(null)
    if (!payload.trim()) {
      setError('payload を入力してください')
      return
    }
    try {
      await submitJob(payload.trim())
      setPayload('')
      setInfo('ジョブを投入しました')
      await refresh()
    } catch (e) {
      setError('ジョブ投入に失敗しました')
    }
  }

  const rows = useMemo(
    () =>
      jobs.map((job) => (
        <tr key={job.id}>
          <td className="mono">{job.id}</td>
          <td>{job.status}</td>
          <td className="mono">{job.workerId ?? '-'}</td>
          <td>{formatTs(job.enqueuedAt)}</td>
          <td>{formatTs(job.startedAt)}</td>
          <td>{formatTs(job.finishedAt)}</td>
          <td className="mono log-cell">{job.log?.slice(0, 80)}</td>
        </tr>
      )),
    [jobs],
  )

  return (
    <div className="page">
      <header className="header">
        <div>
          <p className="eyebrow">Distributed Job System</p>
          <h1>ジョブ状況ダッシュボード</h1>
          <p className="sub">Master/Worker 状態のモニタリングとジョブ投入を行います。</p>
        </div>
        <div className="actions">
          <button className="secondary" onClick={refresh} disabled={loading}>
            再読み込み
          </button>
        </div>
      </header>

      <section className="panel">
        <div className="panel-header">
          <h2>ジョブ投入</h2>
          <p className="sub">payload を入力して送信します。</p>
        </div>
        <div className="form-row">
          <textarea
            value={payload}
            onChange={(e) => setPayload(e.target.value)}
            placeholder="例: demo payload"
            rows={3}
          />
          <button onClick={handleSubmit}>送信</button>
        </div>
        {info && <p className="info">{info}</p>}
        {error && <p className="error">{error}</p>}
      </section>

      <section className="grid">
        <div className="card">
          <p className="label">キュー長</p>
          <p className="metric">{overview?.queue_length ?? '...'}</p>
        </div>
        <div className="card">
          <p className="label">稼働ワーカー</p>
          <p className="metric">{overview?.active_workers ?? '...'}</p>
        </div>
        <div className="card">
          <p className="label">平均レイテンシ (ms)</p>
          <p className="metric">{overview?.avg_latency_ms ?? '...'}</p>
        </div>
      </section>

      <section className="panel">
        <div className="panel-header">
          <h2>最新ジョブ</h2>
          <p className="sub">直近のジョブを 50 件表示しています。</p>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>ID</th>
                <th>Status</th>
                <th>Worker</th>
                <th>Enqueued</th>
                <th>Started</th>
                <th>Finished</th>
                <th>Log</th>
              </tr>
            </thead>
            <tbody>{rows}</tbody>
          </table>
        </div>
      </section>
    </div>
  )
}

function formatTs(value?: number | null) {
  if (!value) return '-'
  const d = new Date(value)
  return d.toLocaleString()
}

export default App
