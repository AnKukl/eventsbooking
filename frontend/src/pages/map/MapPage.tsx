import { Component, lazy, Suspense, useEffect, useMemo, useState, type ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useEvent } from '../../api/booking'
import { CATEGORY_LABEL, type Box, type MapPoint, useMapPoints } from '../../api/map'
import { when } from '../home/format'
import { markerLabel, pageOf } from './MapMarker'
import styles from './MapPage.module.css'

/** Where the map opens when the location is not shared (design/pages/E-buttons): Sopot. */
export const SOPOT: [number, number] = [54.4418, 18.5601]
/** Points are asked for this long after the map stops moving: one request per pan, not one per frame. */
export const BOX_DELAY_MS = 300

/** Leaflet and its tiles load on demand; a failure here must leave the page working (see MapErrorBoundary). */
const MapView = lazy(() => import('./MapView'))

/** About the size of Trójmiasto around a centre: the box of the list when there is no map to take it from. */
function boxAround([lat, lng]: [number, number]): Box {
  return { minLat: lat - 0.12, minLng: lng - 0.25, maxLat: lat + 0.12, maxLng: lng + 0.25 }
}

/** The value, but only once it has stopped changing for `ms`. */
export function useSettled<T>(value: T, ms: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), ms)
    return () => clearTimeout(timer)
  }, [value, ms])
  return settled
}

/**
 * The map: design/pages/H-map. Free places and events inside the visible part of the map, asked for 300 ms after it
 * stops moving; "Только бесплатные" leaves out events that cost money. The list shows the same points.
 */
export function MapPage() {
  const [params, setParams] = useSearchParams()
  const view = params.get('view') === 'list' ? 'list' : 'map'
  const freeOnly = params.get('free') === '1'
  const focusId = Number(params.get('event')) || undefined
  const focused = useEvent(focusId ?? 0, focusId !== undefined)
  const [located, setLocated] = useState<[number, number] | null>(null)
  const [mapFailed, setMapFailed] = useState(false)
  const [mapBox, setMapBox] = useState<Box | null>(null)
  const [text, setText] = useState('')

  // an event page sends ?event=id: open the map on it; otherwise on the visitor, if they allow it, else on Sopot
  const center: [number, number] = useMemo(() => {
    const event = focused.data
    if (event?.latitude != null && event?.longitude != null) return [Number(event.latitude), Number(event.longitude)]
    return located ?? SOPOT
  }, [focused.data, located])

  useEffect(() => {
    navigator.geolocation?.getCurrentPosition(
      (position) => setLocated([position.coords.latitude, position.coords.longitude]),
      () => {},
      { timeout: 5000, maximumAge: 600_000 },
    )
  }, [])

  const showMap = view === 'map' && !mapFailed
  const wanted = showMap ? mapBox : boxAround(center)
  const box = useSettled(wanted, BOX_DELAY_MS)
  const points = useMapPoints(box, freeOnly)

  const shown = useMemo(() => {
    const all = points.data ?? []
    const words = text.trim().toLowerCase()
    return words ? all.filter((point) => point.title.toLowerCase().includes(words)) : all
  }, [points.data, text])

  function set(name: string, value: string | null) {
    const copy = new URLSearchParams(params)
    if (value === null) copy.delete(name)
    else copy.set(name, value)
    setParams(copy, { replace: true })
  }

  const failure = points.isError && (
    <p className={showMap ? `${styles.glass} ${styles.error}` : styles.status} role="alert">
      Не удалось загрузить места. Карта работает: сдвиньте её, чтобы попробовать ещё раз.
    </p>
  )

  return (
    <section>
      <div className={styles.toolbar}>
        <div className={styles.tabs} role="group" aria-label="Вид">
          <button type="button" className={styles.tab} aria-pressed={!showMap} onClick={() => set('view', 'list')}>Список</button>
          <button type="button" className={styles.tab} aria-pressed={showMap} disabled={mapFailed} onClick={() => set('view', null)}>Карта</button>
        </div>
        <button type="button" className={styles.toggle} aria-pressed={freeOnly} onClick={() => set('free', freeOnly ? null : '1')}>
          Только бесплатные
        </button>
      </div>

      {!showMap && (
        <>
          {mapFailed && <p className={styles.notice} role="status">Карта не загрузилась, вот список мест.</p>}
          {failure}
          {points.isPending && box !== null && <p className={styles.status}>Загружаем места…</p>}
          {points.data && <PointList points={shown} />}
        </>
      )}

      {showMap && (
        <div className={styles.area}>
          <MapErrorBoundary onError={() => setMapFailed(true)}>
            <Suspense fallback={<div className={styles.map} aria-busy="true" />}>
              <MapView center={center} points={shown} onBoxChange={setMapBox} onFailed={() => setMapFailed(true)} />
            </Suspense>
          </MapErrorBoundary>
          <div className={`${styles.glass} ${styles.search}`}>
            <span className={styles.small}>Рядом · {placesWord(shown.length)}{freeOnly ? ' · только бесплатные' : ''}</span>
            <h1 className={styles.where}>Карта мест и событий</h1>
            <input className={styles.input} placeholder="Название" aria-label="Название"
              value={text} onChange={(event) => setText(event.target.value)} />
          </div>
          {failure}
        </div>
      )}
    </section>
  )
}

function placesWord(count: number): string {
  if (count % 10 === 1 && count % 100 !== 11) return `${count} место`
  if ([2, 3, 4].includes(count % 10) && ![12, 13, 14].includes(count % 100)) return `${count} места`
  return `${count} мест`
}

function PointList({ points }: { points: MapPoint[] }) {
  if (points.length === 0) {
    return <p className={styles.status}>Здесь пока ничего нет. <Link to="/events?when=week">Все события недели</Link></p>
  }
  return (
    <ul className={styles.list}>
      {points.map((point) => (
        <li key={point.id}>
          <Link to={pageOf(point)} className={styles.item} aria-label={markerLabel(point)}>
            <span className={`${styles.markerPin} ${point.isFree ? styles.pinFree : ''}`} aria-hidden="true" />
            <span className={styles.itemBody}>
              <span className={styles.itemTitle}>{point.title}</span>
              <span className={styles.itemMeta}>
                {[point.category ? CATEGORY_LABEL[point.category] : null, point.date ? when(point.date) : null]
                  .filter(Boolean).join(' · ')}
              </span>
              {point.isFree && <span className={styles.markerLabel}>Бесплатно</span>}
            </span>
          </Link>
        </li>
      ))}
    </ul>
  )
}

/** A Leaflet module that fails to load (offline, blocked, broken bundle) switches the page to the list. */
class MapErrorBoundary extends Component<{ onError: () => void; children: ReactNode }, { failed: boolean }> {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  componentDidCatch() {
    this.props.onError()
  }

  render() {
    return this.state.failed ? null : this.props.children
  }
}
