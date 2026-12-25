export default function LiveStamp({ at }) {
  if (!at) return null
  return (
    <p className="live-stamp">
      <span className="live-stamp-dot" />
      Updated {at.toLocaleTimeString()}
    </p>
  )
}
