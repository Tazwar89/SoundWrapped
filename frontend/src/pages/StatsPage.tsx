import { useEffect, useState } from 'react'
import { useAuth } from '../contexts/AuthContext'
import { api } from '../services/api'
import { shareCard } from '../utils/shareCard'

type Range = 'week' | 'month' | 'all'
interface Track { title: string; artist: string; uploader: string; url: string; plays: number }
interface Stats {
  since: string | null
  totalPlays: number
  tracks: Track[]
  artists: { name: string; plays: number }[]
}

export default function StatsPage() {
  const { isAuthenticated, isLoading, login } = useAuth()
  const [range, setRange] = useState<Range>('week')
  const [stats, setStats] = useState<Stats | null>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    if (!isAuthenticated)
        return

    let current = true
    setStats(null)
    setError('')
    api.get('/stats', { params: { range } })
      .then((r) => current && setStats(r.data))
      .catch(() => current && setError('Could not load your stats.'))

      return () => { current = false }
  }, [isAuthenticated, range])

  const disconnect = async () => {
    if (!window.confirm('Disconnect and delete all your data?'))
        return

    await api.delete('/auth/account')
    localStorage.removeItem('session')
    window.location.href = '/'
  }

  if (isLoading)
    return <p className="p-8 text-center">Loading…</p>

  if (!isAuthenticated)
    return (
      <div className="p-8 text-center">
        <p className="mb-4">Your listening history, week by week.</p>
        <button className="btn-primary" onClick={login}>Connect SoundCloud</button>
      </div>
    )

  return (
    <div className="max-w-2xl mx-auto p-6 space-y-6">
      <div className="flex gap-4">
        {(['week', 'month', 'all'] as Range[]).map((r) => (
          <button key={r} onClick={() => setRange(r)}
            className={r === range ? 'text-orange-400 font-bold' : ''}>
            {r === 'all' ? 'All time' : r === 'week' ? 'Last 7 days' : 'Last 30 days'}
          </button>
        ))}
      </div>
      {error && <p>{error}</p>}
      {stats && (
        <>
          <p>
            {stats.since
              ? `${stats.totalPlays} observed plays. Recording since ${new Date(stats.since).toLocaleDateString()}.`
              : 'Nothing recorded yet. Play something on SoundCloud and check back in 15 minutes.'}
          </p>
          <h2 className="text-xl font-bold">Top tracks</h2>
          <ol className="list-decimal pl-6">
            {stats.tracks.map((t) => (
              <li key={t.url}>
                <a href={t.url} target="_blank" rel="noreferrer">{t.title}</a>
                {' '}({t.artist}, uploaded by {t.uploader}): {t.plays}
              </li>
            ))}
          </ol>
          <h2 className="text-xl font-bold">Top artists</h2>
          <ol className="list-decimal pl-6">
            {stats.artists.map((a) => <li key={a.name}>{a.name}: {a.plays}</li>)}
          </ol>
          <p className="text-sm text-slate-400">Data from SoundCloud.</p>
          <button className="btn-primary"
            onClick={() => shareCard(range, stats.artists.slice(0, 5).map((a) => a.name))}>
            Download share card
          </button>
        </>
      )}
      <button className="block text-sm underline" onClick={disconnect}>
        Disconnect and delete my data
      </button>
    </div>
  )
}