import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, renderHook, screen, waitFor } from '@testing-library/react'
import { BOX_DELAY_MS, MapPage, useSettled } from './MapPage'
import type { Box, MapPoint } from '../../api/map'
import { mockApi, renderAt } from '../../test/render'

/** Stands in for Leaflet: it shows the points it gets and lets a test "move" the map. */
const mapState = vi.hoisted(() => ({ fail: false }))
vi.mock('./MapView', () => ({
  default: ({ points, onBoxChange }: { points: MapPoint[]; onBoxChange: (box: Box) => void }) => {
    if (mapState.fail) throw new Error('leaflet failed to load')
    return (
      <div data-testid="map">
        {points.map((point) => <span key={point.id}>{point.title}</span>)}
        <button type="button" onClick={() => onBoxChange({ minLat: 54.3, minLng: 18.4, maxLat: 54.5, maxLng: 18.7 })}>move A</button>
        <button type="button" onClick={() => onBoxChange({ minLat: 54.4, minLng: 18.5, maxLat: 54.6, maxLng: 18.8 })}>move B</button>
      </div>
    )
  },
}))

const POINTS: MapPoint[] = [
  { id: 7, kind: 'PLACE', title: 'Brama Wyżynna', category: 'ARCHITECTURE', isFree: true, latitude: 54.35, longitude: 18.64, shortDescription: '' },
  { id: 9, kind: 'EVENT', title: 'Концерт', isFree: false, latitude: 54.44, longitude: 18.56, shortDescription: '', date: new Date(Date.now() + 86_400_000).toISOString() },
]

const mapCalls = (calls: ReturnType<typeof mockApi>) => calls.filter((call) => call.path.startsWith('/api/map/points'))
const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

beforeEach(() => {
  mapState.fail = false
})

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('the 300 ms after a move (fake timers)', () => {
  it('a new box is taken exactly 300 ms after the last move; a move in between starts the wait again', () => {
    vi.useFakeTimers()
    const { result, rerender } = renderHook(({ value }) => useSettled(value, BOX_DELAY_MS), { initialProps: { value: 'A' } })

    rerender({ value: 'B' })
    act(() => vi.advanceTimersByTime(200))
    rerender({ value: 'C' })
    act(() => vi.advanceTimersByTime(BOX_DELAY_MS - 1))
    expect(result.current).toBe('A')
    act(() => vi.advanceTimersByTime(1))
    expect(result.current).toBe('C')
  })
})

describe('MapPage (H-map): free places and events', () => {
  it('asks for the points of the visible box once the map stops moving, once per stop', async () => {
    const calls = mockApi({ 'GET /api/map/points': { body: POINTS } })
    renderAt('/map', <MapPage />)
    await screen.findByTestId('map')

    fireEvent.click(screen.getByRole('button', { name: 'move A' }))
    await sleep(50)
    fireEvent.click(screen.getByRole('button', { name: 'move B' }))
    await sleep(100)
    expect(mapCalls(calls)).toHaveLength(0)

    expect(await screen.findByText('Brama Wyżynna')).toBeInTheDocument()
    expect(mapCalls(calls).map((call) => call.path)).toEqual(['/api/map/points?minLat=54.4&minLng=18.5&maxLat=54.6&maxLng=18.8'])
  })

  it('"Только бесплатные" sends freeOnly=true', async () => {
    const calls = mockApi({ 'GET /api/map/points': { body: POINTS } })
    renderAt('/map', <MapPage />)
    await screen.findByTestId('map')
    fireEvent.click(screen.getByRole('button', { name: 'move A' }))
    await screen.findByText('Brama Wyżynna')

    fireEvent.click(screen.getByRole('button', { name: 'Только бесплатные' }))

    expect(screen.getByRole('button', { name: 'Только бесплатные' })).toHaveAttribute('aria-pressed', 'true')
    await waitFor(() => expect(mapCalls(calls)).toHaveLength(2))
    expect(mapCalls(calls)[0].path).not.toContain('freeOnly')
    expect(mapCalls(calls)[1].path).toContain('freeOnly=true')
  })

  it('a failed request shows a message and the map stays usable', async () => {
    let fail = true
    mockApi({ 'GET /api/map/points': () => (fail ? { status: 503, body: { status: 503, title: 'Service Unavailable' } } : { body: POINTS }) })
    renderAt('/map', <MapPage />)
    await screen.findByTestId('map')
    fireEvent.click(screen.getByRole('button', { name: 'move A' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось загрузить места')
    expect(screen.getByTestId('map')).toBeInTheDocument()

    fail = false
    fireEvent.click(screen.getByRole('button', { name: 'move B' }))
    expect(await screen.findByText('Brama Wyżynna')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('a map that cannot load leaves the page working: the list of the points around is shown', async () => {
    mapState.fail = true
    vi.spyOn(console, 'error').mockImplementation(() => {})
    mockApi({ 'GET /api/map/points': { body: POINTS } })
    renderAt('/map', <MapPage />)

    expect(await screen.findByRole('status')).toHaveTextContent('Карта не загрузилась, вот список мест.')
    expect(await screen.findByRole('link', { name: 'Brama Wyżynna, бесплатно' })).toHaveAttribute('href', '/events/7')
    expect(screen.getByRole('button', { name: 'Карта' })).toBeDisabled()
  })

  it('the list view needs no map at all', async () => {
    mockApi({ 'GET /api/map/points': { body: POINTS } })
    renderAt('/map', <MapPage />, '/map?view=list')

    expect(await screen.findByRole('link', { name: /Концерт/ })).toHaveAttribute('href', '/events/9')
    expect(screen.queryByTestId('map')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Список' })).toHaveAttribute('aria-pressed', 'true')
  })
})
