// Timeline and slider for the loop: a solid track for the past hour, a dashed one for the
// forecast, a small tick for every frame, a larger tick at the newest scan and a dot at the
// frame being shown. Pressing or dragging it picks the nearest frame.

import { useRef, useState } from 'react'
import type { KeyboardEvent, PointerEvent } from 'react'

type Props = {
  // frame times, oldest first; frames after `latest` are forecasts
  times: number[]
  latest: number
  current: number
  onScrub: (index: number) => void
}

export function Timeline({ times, latest, current, onScrub }: Props) {
  const track = useRef<HTMLDivElement>(null)
  const [pressed, setPressed] = useState(false)
  const start = times[0]
  const end = times[times.length - 1]
  const fraction = (index: number) => (end <= start ? 0 : Math.min(1, Math.max(0, (times[index] - start) / (end - start))))
  const percent = (index: number) => `${fraction(index) * 100}%`
  const hasForecast = times.length > latest + 1
  const shown = Math.min(times.length - 1, Math.max(0, current))

  const scrubTo = (event: PointerEvent, force: boolean) => {
    const box = track.current!.getBoundingClientRect()
    const position = (event.clientX - box.left) / box.width
    let nearest = 0
    times.forEach((_, index) => {
      if (Math.abs(fraction(index) - position) < Math.abs(fraction(nearest) - position)) {
        nearest = index
      }
    })
    if (nearest !== current || force) {
      onScrub(nearest)
    }
  }

  const onKeyDown = (event: KeyboardEvent) => {
    const step = event.key === 'ArrowRight' || event.key === 'ArrowUp' ? 1 : event.key === 'ArrowLeft' || event.key === 'ArrowDown' ? -1 : 0
    const target = Math.min(times.length - 1, Math.max(0, shown + step))
    if (step !== 0 && target !== shown) {
      event.preventDefault()
      onScrub(target)
    }
  }

  return (
    <div
      className="timeline"
      role="slider"
      tabIndex={0}
      aria-label="Radar timeline. Drag to pick a time."
      aria-valuemin={0}
      aria-valuemax={times.length - 1}
      aria-valuenow={shown}
      onKeyDown={onKeyDown}
      onPointerDown={(event) => {
        event.currentTarget.setPointerCapture(event.pointerId)
        setPressed(true)
        scrubTo(event, true)
      }}
      onPointerMove={(event) => pressed && scrubTo(event, false)}
      onPointerUp={() => setPressed(false)}
      onPointerCancel={() => setPressed(false)}
    >
      <div className="timeline-track" ref={track}>
        <div className="timeline-past" style={{ width: percent(latest) }} />
        {hasForecast && <div className="timeline-future" style={{ left: percent(latest) }} />}
        {times.map((time, index) => (
          <div key={time} className={index > latest ? 'timeline-tick forecast' : 'timeline-tick'} style={{ left: percent(index) }} />
        ))}
        <div className="timeline-latest" style={{ left: percent(latest) }} />
        <div
          className={`timeline-dot${shown > latest ? ' forecast' : ''}${pressed ? ' pressed' : ''}`}
          style={{ left: percent(shown) }}
        />
      </div>
      <div className="timeline-labels">
        <span style={{ width: hasForecast ? percent(latest) : '100%' }}>Past hour</span>
        {hasForecast && <span className="forecast">Forecast</span>}
      </div>
    </div>
  )
}
