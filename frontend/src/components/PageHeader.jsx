export default function PageHeader({ title, note, children }) {
  return (
    <div className="page-header mb-5 flex flex-wrap items-end justify-between gap-4 pt-7">
      <div>
        <p className="overview-kicker">FraudGuard / Risk operations</p>
        <h2 className="overview-title mt-1">{title}</h2>
        <div className="mt-1">{note}</div>
      </div>
      {children}
    </div>
  )
}
