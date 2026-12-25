export default function Mark({ className = 'size-7' }) {
  return (
    <svg viewBox="0 0 28 28" className={className} fill="none" aria-hidden="true">
      <path
        d="M14 2.5 23 6v6.2c0 6.1-3.7 10.1-9 13.3-5.3-3.2-9-7.2-9-13.3V6l9-3.5Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinejoin="round"
      />
      <path d="M8.8 14h10.4" stroke="currentColor" strokeWidth="1.4" strokeLinecap="round" opacity=".7" />
      <circle cx="14" cy="14" r="2.3" fill="#d46a62" stroke="#111b24" strokeWidth="1" />
    </svg>
  )
}
