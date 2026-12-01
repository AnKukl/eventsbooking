import { useEffect, useMemo, useRef, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { MapContainer, Marker, TileLayer, ZoomControl, useMap, useMapEvents } from 'react-leaflet'
import type { Box, MapPoint } from '../../api/map'
import { MapMarker } from './MapMarker'
import styles from './MapPage.module.css'

export const ATTRIBUTION = '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'

/**
 * The map of design/pages/H-map on react-leaflet with OpenStreetMap tiles (no key, no paid API). Reports the visible box
 * when the map is ready and after every move; `onFailed` is called when no tile at all can be loaded.
 */
export default function MapView({ center, points, onBoxChange, onFailed }: {
  center: [number, number]
  points: MapPoint[]
  onBoxChange: (box: Box) => void
  onFailed: () => void
}) {
  const loaded = useRef(0)
  const failed = useRef(0)

  return (
    <MapContainer center={center} zoom={13} zoomControl={false} className={styles.map} aria-label="Карта">
      <TileLayer
        url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        maxZoom={19}
        attribution={ATTRIBUTION}
        eventHandlers={{
          tileload: () => { loaded.current++ },
          tileerror: () => {
            failed.current++
            if (loaded.current === 0 && failed.current >= 4) onFailed()
          },
        }}
      />
      {/* the top left corner belongs to the search panel of the board */}
      <ZoomControl position="bottomleft" />
      <Recenter center={center} />
      <BoxReporter onBoxChange={onBoxChange} />
      {points.map((point) => (
        <PortalMarker key={point.id} position={[point.latitude, point.longitude]}>
          <MapMarker point={point} />
        </PortalMarker>
      ))}
    </MapContainer>
  )
}

function toBox(bounds: L.LatLngBounds): Box {
  return { minLat: bounds.getSouth(), minLng: bounds.getWest(), maxLat: bounds.getNorth(), maxLng: bounds.getEast() }
}

function BoxReporter({ onBoxChange }: { onBoxChange: (box: Box) => void }) {
  const map = useMapEvents({ moveend: () => onBoxChange(toBox(map.getBounds())) })
  useEffect(() => {
    map.whenReady(() => onBoxChange(toBox(map.getBounds())))
    // once: later boxes come from moveend
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [map])
  return null
}

/** MapContainer takes `center` only once; the visitor's location may arrive later. */
function Recenter({ center }: { center: [number, number] }) {
  const map = useMap()
  const first = useRef(true)
  useEffect(() => {
    if (first.current) {
      first.current = false
      return
    }
    map.setView(center, map.getZoom())
  }, [map, center[0], center[1]]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

/**
 * A Leaflet marker whose icon is a React element: the marker button keeps its React handlers, focus and aria-label.
 * Leaflet's own marker is not interactive and not focusable, so there is one button per point, not two.
 */
function PortalMarker({ position, children }: { position: [number, number]; children: ReactNode }) {
  const element = useMemo(() => {
    const div = document.createElement('div')
    // a press on the button must not start dragging the map
    L.DomEvent.disableClickPropagation(div)
    return div
  }, [])
  // a 0×0 box exactly on the point; the button is centred on it by CSS, whatever its width ("Бесплатно" or not)
  const icon = useMemo(() => L.divIcon({ html: element, className: styles.markerIcon, iconSize: [0, 0], iconAnchor: [0, 0] }), [element])
  return (
    <>
      <Marker position={position} icon={icon} interactive={false} keyboard={false} />
      {createPortal(children, element)}
    </>
  )
}
