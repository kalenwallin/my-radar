// Material icons used by the radar screen (the same shapes as the app's drawables).

const Icon = ({ path, size = 24 }: { path: string; size?: number }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
    <path d={path} />
  </svg>
)

export const PlayIcon = () => <Icon path="M8 5v14l11-7z" />
export const PauseIcon = () => <Icon path="M6 19h4V5H6v14zm8-14v14h4V5h-4z" />
export const StopIcon = () => <Icon path="M6 6h12v12H6z" />
export const MoreIcon = () => (
  <Icon path="M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z" />
)
export const WarningIcon = () => <Icon size={28} path="M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z" />
export const MyLocationIcon = () => (
  <Icon
    size={26}
    path="M12 8c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zm8.94 3A8.994 8.994 0 0 0 13 3.06V1h-2v2.06A8.994 8.994 0 0 0 3.06 11H1v2h2.06A8.994 8.994 0 0 0 11 20.94V23h2v-2.06A8.994 8.994 0 0 0 20.94 13H23v-2h-2.06zM12 19c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z"
  />
)
export const ChevronIcon = () => <Icon path="M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z" />

// a radar scope: rings, sweep line, center dot
export const RadarSiteIcon = () => (
  <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true">
    <circle cx="12" cy="12" r="9" strokeWidth="2" />
    <circle cx="12" cy="12" r="4.5" strokeWidth="1.5" />
    <path d="M12 12 17.8 6.2" strokeWidth="2" strokeLinecap="round" />
    <circle cx="12" cy="12" r="1.7" fill="currentColor" stroke="none" />
  </svg>
)

export const Checkbox = ({ checked }: { checked: boolean }) =>
  checked ? (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
      <rect x="3" y="3" width="18" height="18" rx="2" fill="#3DDC84" />
      <path d="M7.5 12.4l3 3 6-6.4" fill="none" stroke="#0A1622" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  ) : (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
      <rect x="4" y="4" width="16" height="16" rx="1" fill="none" stroke="rgba(255,255,255,0.45)" strokeWidth="2" />
    </svg>
  )

export const Radio = ({ checked }: { checked: boolean }) => (
  <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
    <circle cx="12" cy="12" r="8" fill="none" stroke={checked ? '#3DDC84' : 'rgba(255,255,255,0.45)'} strokeWidth="2" />
    {checked && <circle cx="12" cy="12" r="4.2" fill="#3DDC84" />}
  </svg>
)
