// The radar screen: a full-window radar map with a title, an optional warning banner and a
// small control card. The web version of the app's activity_simple_radar layout.

import { memo, useCallback, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import type { AlertInfo, Rgb } from '#/radar/alerts'
import { IMAGERY_CHOICES, NEAR_RADARS, RadarController, SPEED_LABELS, formatUntil } from '#/radar/controller'
import type { PickerOption, RadarState } from '#/radar/controller'
import { MAX_DBZ, MIN_DBZ, buildPalette, levelOf } from '#/radar/palette'
import { Checkbox, ChevronIcon, MoreIcon, MyLocationIcon, PauseIcon, PlayIcon, Radio, RadarSiteIcon, StopIcon, WarningIcon } from './icons'
import { Timeline } from './Timeline'

const rgb = ([r, g, b]: Rgb) => `rgb(${r}, ${g}, ${b})`

// The color key samples the same palette the map uses, so it always matches the radar.
const LEGEND_GRADIENT = (() => {
  const palette = buildPalette()
  const stops = Array.from({ length: 66 }, (_, i) => {
    const level = levelOf(MIN_DBZ + ((MAX_DBZ - MIN_DBZ) * i) / 65)
    return `rgb(${palette[level * 4]}, ${palette[level * 4 + 1]}, ${palette[level * 4 + 2]})`
  })
  return `linear-gradient(to right, ${stops.join(', ')})`
})()

const INITIAL_STATE: RadarState = {
  title: 'MyRadar',
  status: 'Loading radar…',
  statusTone: 'normal',
  loopMode: 'live',
  timeline: null,
  speedIndex: 1,
  banner: null,
  alertKey: [],
  showLight: true,
  showClutter: true,
  imagery: 0,
  pickerOptions: [],
  alertSheet: null,
  toast: null,
}

export function RadarScreen() {
  const canvas = useRef<HTMLCanvasElement>(null)
  const [controller, setController] = useState<RadarController | null>(null)
  const [state, setState] = useState(INITIAL_STATE)
  const [failed, setFailed] = useState(false)
  const [menuOpen, setMenuOpen] = useState(false)
  const [pickerOpen, setPickerOpen] = useState(false)
  const closePicker = useCallback(() => setPickerOpen(false), [])

  useEffect(() => {
    let created: RadarController
    try {
      created = new RadarController(canvas.current!)
    } catch {
      setFailed(true)
      return
    }
    const unsubscribe = created.subscribe(() => setState(created.getState()))
    setState(created.getState())
    setController(created)
    created.start()
    return () => {
      unsubscribe()
      created.dispose()
      setController(null)
    }
  }, [])

  useMapGestures(canvas, controller)

  const { loopMode } = state
  const loopOpen = loopMode === 'playing' || loopMode === 'paused'
  const play = {
    live: { label: 'Play past & future', icon: <PlayIcon /> },
    loading: { label: 'Stop', icon: <StopIcon /> },
    playing: { label: 'Pause', icon: <PauseIcon /> },
    paused: { label: 'Play', icon: <PlayIcon /> },
  }[loopMode]

  return (
    <main className="screen">
      <canvas ref={canvas} className="map" aria-label="Radar map" />

      <header className="top">
        <div className="toolbar">
          <button type="button" className="title" onClick={() => setPickerOpen(true)}>
            <span className="title-text">{state.title}</span>
            <span className="subtitle">Tap to choose visible radars</span>
          </button>
          <button type="button" className="icon-button" aria-label="More options" aria-haspopup="menu" onClick={() => setMenuOpen(true)}>
            <MoreIcon />
          </button>
        </div>
        {state.banner !== null && (
          <button type="button" className="banner" style={{ background: rgb(state.banner.color) }} onClick={() => controller?.openBanner()}>
            <WarningIcon />
            <span className="banner-text">
              <span className="banner-title">{state.banner.title}</span>
              <span className="banner-detail">{state.banner.detail}</span>
            </span>
          </button>
        )}
      </header>

      <section className="panel" aria-label="Radar controls">
        {/* colors of the watches / warnings shaded on the map; hidden when there are none */}
        {state.alertKey.length > 0 && (
          <div className="alert-key">
            {state.alertKey.map((kind) => (
              <span key={kind.event}>
                <span style={{ color: rgb(kind.color) }}>■</span> {kind.event}
              </span>
            ))}
          </div>
        )}

        {/* while the loop is open: past hour / forecast slider and the way back to live radar */}
        {loopOpen && state.timeline !== null && (
          <div className="timeline-row">
            <Timeline {...state.timeline} onScrub={(index) => controller?.scrubLoop(index)} />
            <button type="button" className="button secondary live" aria-label="Back to live radar" onClick={() => controller?.closeLoop()}>
              Live
            </button>
          </div>
        )}

        <p className={`status ${state.statusTone}`} role="status">
          {failed ? "This browser can't draw the radar map (WebGL 2 is needed)." : state.status}
        </p>

        <div className="legend" role="img" aria-label="Color key: light, moderate, heavy and severe rain or snow" style={{ background: LEGEND_GRADIENT }} />
        {/* widths match the dBZ ranges of the key: light 5-30, moderate 30-45, heavy 45-55, severe 55-70 */}
        <div className="legend-labels" aria-hidden="true">
          <span style={{ flex: 25 }}>Light</span>
          <span style={{ flex: 15 }}>Moderate</span>
          <span style={{ flex: 10 }}>Heavy</span>
          <span style={{ flex: 15, textAlign: 'end' }}>Severe</span>
        </div>

        <div className="buttons">
          <button type="button" className="button primary" onClick={() => controller?.onPlayButton()}>
            {play.icon}
            {play.label}
          </button>
          {loopOpen && (
            <button
              type="button"
              className="button secondary square"
              aria-label={`Playback speed ${SPEED_LABELS[state.speedIndex]}. Tap to change.`}
              onClick={() => controller?.changeSpeed()}
            >
              {SPEED_LABELS[state.speedIndex]}
            </button>
          )}
          <button type="button" className="button secondary square" aria-label="My location" onClick={() => controller?.goToMyLocation()}>
            <MyLocationIcon />
          </button>
        </div>
      </section>

      {menuOpen && controller !== null && <Menu state={state} controller={controller} onClose={() => setMenuOpen(false)} onChoose={() => setPickerOpen(true)} />}
      {pickerOpen && controller !== null && <Picker options={state.pickerOptions} controller={controller} onClose={closePicker} />}
      {state.alertSheet !== null && <AlertSheet alerts={state.alertSheet} onClose={() => controller?.closeAlertSheet()} />}
      {state.toast !== null && (
        <div className="toast" role="status">
          {state.toast}
        </div>
      )}
    </main>
  )
}

// Drag to pan, wheel or pinch to zoom, double click to zoom in; a plain click reads the alerts there.
function useMapGestures(canvas: React.RefObject<HTMLCanvasElement | null>, controller: RadarController | null) {
  useEffect(() => {
    const element = canvas.current
    if (element === null || controller === null) {
      return
    }
    const renderer = controller.renderer
    const pointers = new Map<number, { x: number; y: number }>()
    let moved = 0
    let pinch = 0
    let multiTouch = false

    const resize = () => {
      renderer.setSize(element.clientWidth, element.clientHeight, Math.min(window.devicePixelRatio || 1, 3))
      controller.onMapViewportChanged()
    }
    const observer = new ResizeObserver(resize)
    observer.observe(element)
    resize()

    const local = (event: MouseEvent) => {
      const box = element.getBoundingClientRect()
      return { x: event.clientX - box.left, y: event.clientY - box.top }
    }
    const spread = () => {
      const [a, b] = [...pointers.values()]
      return Math.hypot(a.x - b.x, a.y - b.y)
    }
    const onDown = (event: PointerEvent) => {
      element.setPointerCapture(event.pointerId)
      pointers.set(event.pointerId, local(event))
      if (pointers.size === 1) {
        moved = 0
        multiTouch = false
      } else if (pointers.size === 2) {
        multiTouch = true
        pinch = spread()
      }
    }
    const onMove = (event: PointerEvent) => {
      const last = pointers.get(event.pointerId)
      if (last === undefined) {
        return
      }
      const now = local(event)
      pointers.set(event.pointerId, now)
      moved += Math.hypot(now.x - last.x, now.y - last.y)
      if (moved < 4) {
        return
      }
      controller.onUserMovedMap()
      renderer.panBy((now.x - last.x) / pointers.size, (now.y - last.y) / pointers.size)
      if (pointers.size === 2) {
        const [a, b] = [...pointers.values()]
        const distance = spread()
        if (pinch > 0 && distance > 0) {
          renderer.zoomAt((a.x + b.x) / 2, (a.y + b.y) / 2, distance / pinch)
        }
        pinch = distance
      }
    }
    const onUp = (event: PointerEvent) => {
      const wasTap = pointers.size === 1 && pointers.has(event.pointerId) && moved < 4 && !multiTouch && event.type === 'pointerup'
      pointers.delete(event.pointerId)
      if (wasTap) {
        const { x, y } = local(event)
        controller.onMapTap(x, y)
      }
    }
    const onWheel = (event: WheelEvent) => {
      event.preventDefault()
      const { x, y } = local(event)
      // a wheel notch is about 100; trackpads send many small steps
      const delta = event.deltaMode === 1 ? event.deltaY * 33 : event.deltaY
      controller.onUserMovedMap()
      renderer.zoomAt(x, y, Math.exp(-delta * (event.ctrlKey ? 0.01 : 0.0022)))
    }
    const onDoubleClick = (event: MouseEvent) => {
      const { x, y } = local(event)
      controller.onUserMovedMap()
      renderer.zoomAt(x, y, 2)
    }
    element.addEventListener('pointerdown', onDown)
    element.addEventListener('pointermove', onMove)
    element.addEventListener('pointerup', onUp)
    element.addEventListener('pointercancel', onUp)
    element.addEventListener('wheel', onWheel, { passive: false })
    element.addEventListener('dblclick', onDoubleClick)
    return () => {
      observer.disconnect()
      element.removeEventListener('pointerdown', onDown)
      element.removeEventListener('pointermove', onMove)
      element.removeEventListener('pointerup', onUp)
      element.removeEventListener('pointercancel', onUp)
      element.removeEventListener('wheel', onWheel)
      element.removeEventListener('dblclick', onDoubleClick)
    }
  }, [canvas, controller])
}

function useEscape(onClose: () => void) {
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => event.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
}

// The overflow menu.
function Menu({ state, controller, onClose, onChoose }: { state: RadarState; controller: RadarController; onClose: () => void; onChoose: () => void }) {
  const [imageryOpen, setImageryOpen] = useState(false)
  useEscape(onClose)
  const item = (label: string, action: () => void, trailing?: ReactNode, role = 'menuitem', checked?: boolean) => (
    <button key={label} type="button" role={role} aria-checked={checked} className="menu-item" onClick={action}>
      <span>{label}</span>
      {trailing}
    </button>
  )
  const closing = (action: () => void) => () => {
    action()
    onClose()
  }
  return (
    <div className="scrim clear" onClick={onClose}>
      <div className="menu" role="menu" onClick={(event) => event.stopPropagation()}>
        {imageryOpen ? (
          IMAGERY_CHOICES.map((choice, index) =>
            item(choice.label, closing(() => controller.setImagery(index)), <Radio checked={state.imagery === index} />, 'menuitemradio', state.imagery === index),
          )
        ) : (
          <>
            {item('Refresh', closing(() => controller.refresh()))}
            {item('Choose radars', closing(onChoose))}
            {item('Show light precipitation', closing(() => controller.setShowLight(!state.showLight)), <Checkbox checked={state.showLight} />, 'menuitemcheckbox', state.showLight)}
            {item(
              'Show birds & ground clutter',
              closing(() => controller.setShowClutter(!state.showClutter)),
              <Checkbox checked={state.showClutter} />,
              'menuitemcheckbox',
              state.showClutter,
            )}
            {item('Satellite imagery', () => setImageryOpen(true), <ChevronIcon />)}
          </>
        )}
      </div>
    </div>
  )
}

function Sheet({ label, onClose, children }: { label: string; onClose: () => void; children: ReactNode }) {
  useEscape(onClose)
  return (
    <div className="scrim" onClick={onClose}>
      <div className="sheet" role="dialog" aria-modal="true" aria-label={label} onClick={(event) => event.stopPropagation()}>
        <div className="sheet-handle" />
        {children}
      </div>
    </div>
  )
}

const Picker = memo(function Picker({ options, controller, onClose }: { options: PickerOption[]; controller: RadarController; onClose: () => void }) {
  const [query, setQuery] = useState('')
  const list = useRef<HTMLDivElement>(null)
  const selectedCount = options.filter((option) => option.selected).length
  const nearby = options.filter((option) => option.nearby)
  const terms = query.toLowerCase().split(/[\s,]+/).filter(Boolean)
  const matches = options.filter((option) => {
    const name = option.name.toLowerCase()
    const id = option.id.toLowerCase()
    return terms.every((term) => name.includes(term) || id.includes(term))
  })
  return (
    <Sheet label="Choose radars" onClose={onClose}>
      <h2 className="sheet-title">Choose radars</h2>
      <input
        className="picker-search"
        type="search"
        aria-label="Search by city or station ID"
        placeholder="Search by city or station ID"
        value={query}
        onChange={(event) => {
          setQuery(event.target.value)
          if (list.current !== null) list.current.scrollTop = 0
        }}
      />
      <div className="sheet-actions">
        <button type="button" className="text-button" disabled={nearby.every((option) => option.selected)} onClick={() => controller.setSitesSelected(nearby.map((option) => option.code), true)}>
          Select nearby
        </button>
        <button
          type="button"
          className="text-button"
          disabled={selectedCount === options.length}
          onClick={() => controller.setSitesSelected(options.map((option) => option.code), true, { rememberDefaults: true })}
        >
          Select all
        </button>
        <button
          type="button"
          className="text-button"
          disabled={selectedCount === 0}
          onClick={() => controller.setSitesSelected(options.filter((option) => option.nearby || option.selected).map((option) => option.code), false)}
        >
          Deselect all
        </button>
      </div>
      {selectedCount > NEAR_RADARS ? (
        <p className="sheet-subtitle" role="status">{selectedCount} selected. Zoom out to see them together.</p>
      ) : null}
      <div className="sheet-list" ref={list}>
        {matches.length === 0 ? <p className="picker-empty" role="status">No matching radar stations</p> : null}
        {matches.map((option) => (
          <button
            key={option.code}
            type="button"
            role="checkbox"
            aria-checked={option.selected}
            className={option.selected ? 'option selected' : 'option'}
            onClick={() => controller.setSitesSelected([option.code], !option.selected)}
          >
            <span className="option-icon">
              <RadarSiteIcon />
            </span>
            <span className="option-text">
              <span className="option-title">{option.name}</span>
              <span className="option-detail">{option.id} · {option.distance} mi away</span>
            </span>
            <Checkbox checked={option.selected} />
          </button>
        ))}
      </div>
      <button type="button" className="text-button wide" onClick={onClose}>
        Done
      </button>
    </Sheet>
  )
})

// What the alerts at a tapped place say.
function AlertSheet({ alerts, onClose }: { alerts: AlertInfo[]; onClose: () => void }) {
  return (
    <Sheet label="Alerts here" onClose={onClose}>
      <div className="sheet-list padded">
        {alerts.map((alert, index) => {
          const until = formatUntil(alert.endsMillis)
          const meta = [until === '' ? '' : `Until ${until}`, alert.text.sender].filter((part) => part !== '').join(' · ')
          return (
            <article key={alert.url} className="alert">
              {index > 0 && <hr />}
              {/* the square is in the map color, like the key */}
              <h2 className="alert-title">
                <span style={{ color: rgb(alert.color) }}>■</span> {alert.event}
              </h2>
              {meta !== '' && <p className="alert-meta">{meta}</p>}
              {alert.text.area !== '' && <p className="alert-meta area">{alert.text.area}</p>}
              {alert.text.headline !== '' && <p className="alert-headline">{alert.text.headline}</p>}
              <p className="alert-body">{alert.text.description || "The alert text isn't available right now."}</p>
              {alert.text.instruction !== '' && (
                <>
                  <h3 className="alert-label">What to do</h3>
                  <p className="alert-body tight">{alert.text.instruction}</p>
                </>
              )}
            </article>
          )
        })}
      </div>
      <button type="button" className="text-button wide" onClick={onClose}>
        Close
      </button>
    </Sheet>
  )
}

