export default function PrivacyPage() {
  return (
    <div className="max-w-2xl mx-auto p-6 space-y-4">
      <h1 className="text-2xl font-bold">Privacy</h1>
      <h2 className="text-xl font-bold">What we store</h2>
      <p>Your SoundCloud ID, username and avatar link, your SoundCloud login tokens, a list of the track IDs currently in your recently played list, and the ID of each new track we see there with the time we saw it. We also store a scrambled (hashed) copy of your sign-in key.</p>
      <p>Your browser keeps the sign-in key in local storage so you stay signed in for up to 30 days.</p>
      <h2 className="text-xl font-bold">How we use it</h2>
      <p>Only to show you your own listening stats. We do not sell it or send it to AI services.</p>
      <h2 className="text-xl font-bold">Who else handles it</h2>
      <p>Render hosts the site and Supabase hosts the database, so they process this data for us and may log your IP address. The site loads fonts from Google, which also receives your IP address.</p>
      <h2 className="text-xl font-bold">How long we keep it, and deleting it</h2>
      <p>We keep it until you disconnect. “Disconnect and delete my data” removes it from our database straight away.</p>
      <p>If you remove this app’s access in your SoundCloud settings, we delete your data as soon as we can. You can also email tazwar.sikder@outlook.com, and we will delete it within 7 days.</p>
      <p className="text-sm text-slate-400">SoundWrapped is not affiliated with or endorsed by SoundCloud.</p>
    </div>
  )
}