import { describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import MapView from './MapView'
import type { MapPoint } from '../../api/map'
import { renderAt } from '../../test/render'

const POINTS: MapPoint[] = [
  { id: 7, kind: 'PLACE', title: 'Brama Wyżynna', category: 'ARCHITECTURE', isFree: true, latitude: 54.35, longitude: 18.64, shortDescription: '' },
  { id: 8, kind: 'PLACE', title: 'Molo w Sopocie', category: 'VIEWPOINT', isFree: true, latitude: 54.447, longitude: 18.57, shortDescription: '' },
]

describe('MapView (react-leaflet)', () => {
  it('credits OpenStreetMap, puts every point on the map as a button and reports the visible box', () => {
    const onBoxChange = vi.fn()
    renderAt('/map', <MapView center={[54.44, 18.56]} points={POINTS} onBoxChange={onBoxChange} onFailed={() => {}} />)

    expect(screen.getByText(/OpenStreetMap/).closest('.leaflet-control-attribution')).toHaveTextContent('© OpenStreetMap contributors')
    const markers = document.querySelector('.leaflet-marker-pane') as HTMLElement
    expect(within(markers).getByRole('button', { name: 'Brama Wyżynna, бесплатно' })).toBeInTheDocument()
    expect(within(markers).getByRole('button', { name: 'Molo w Sopocie, бесплатно' })).toBeInTheDocument()
    // Leaflet's own marker element is neither focusable nor a second button
    expect(within(markers).getAllByRole('button')).toHaveLength(2)
    expect(onBoxChange).toHaveBeenCalledWith(expect.objectContaining({ minLat: expect.any(Number), maxLng: expect.any(Number) }))
  })
})
