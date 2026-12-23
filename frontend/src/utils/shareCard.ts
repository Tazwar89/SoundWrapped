export function shareCard(range: string, artists: string[]) {
  const canvas = document.createElement('canvas')
  canvas.width = 1080
  canvas.height = 1920
  const g = canvas.getContext('2d')!
  g.fillStyle = '#0f172a'
  g.fillRect(0, 0, 1080, 1920)
  g.fillStyle = '#f97316'
  g.font = 'bold 72px sans-serif'
  g.fillText(range === 'all' ? 'My top artists' : `My top artists, last ${range === 'week' ? 7 : 30} days`, 80, 300, 920)
  g.fillStyle = '#ffffff'
  g.font = '56px sans-serif'
  artists.forEach((name, i) => g.fillText(`${i + 1}. ${name}`, 80, 520 + i * 160, 920))
  g.font = '40px sans-serif'
  g.fillText('Data from SoundCloud', 80, 1800)

  const link = document.createElement('a')
  link.download = 'top-artists.png'
  link.href = canvas.toDataURL('image/png')
  link.click()
}