import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, screen } from '@testing-library/react'
import { MapMarker, markerLabel } from './MapMarker'
import { CLOSE_DELAY_MS, OPEN_DELAY_MS } from '../../components/preview/HoverPreview'
import type { MapPoint } from '../../api/map'
import { renderAt } from '../../test/render'

const PLACE: MapPoint = {
  id: 7, kind: 'PLACE', title: 'Brama Wyżynna', category: 'ARCHITECTURE', isFree: true, latitude: 54.35, longitude: 18.64,
  shortDescription: 'Историческая городская брама.', imageUrl: undefined,
}
const EVENT: MapPoint = {
  id: 9, kind: 'EVENT', title: 'Концерт', isFree: false, latitude: 54.44, longitude: 18.56, shortDescription: '',
  imageUrl: '/api/media/9.png', date: new Date(Date.now() + 86_400_000).toISOString(),
}

async function advance(ms: number) {
  await act(async () => {
    vi.advanceTimersByTime(ms)
  })
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(hover: hover)', media: query, addEventListener() {}, removeEventListener() {} }))
})

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

const marker = () => screen.getByRole('button', { name: 'Brama Wyżynna, бесплатно' })

describe('map marker', () => {
  it('is a button named "<title>, бесплатно" and shows "Бесплатно"; an event that costs money says its date', () => {
    renderAt('/map', <><MapMarker point={PLACE} /><MapMarker point={EVENT} /></>)

    expect(marker()).toHaveTextContent('Бесплатно')
    expect(marker()).toHaveAttribute('aria-label', 'Brama Wyżynna, бесплатно')
    expect(markerLabel(EVENT)).toMatch(/^Концерт, /)
    expect(screen.getByRole('button', { name: markerLabel(EVENT) })).not.toHaveTextContent('Бесплатно')
  })

  it('hover opens the preview after exactly 2000 ms; leaving it closes it after exactly 200 ms', async () => {
    renderAt('/map', <MapMarker point={PLACE} />)

    fireEvent.pointerEnter(marker(), { pointerType: 'mouse' })
    await advance(OPEN_DELAY_MS - 1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await advance(1)
    const dialog = screen.getByRole('dialog', { name: 'Предпросмотр: Brama Wyżynna' })

    fireEvent.pointerLeave(dialog, { pointerType: 'mouse' })
    await advance(CLOSE_DELAY_MS - 1)
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    await advance(1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('the preview shows the photo or a placeholder, the title, the category and the short description', async () => {
    renderAt('/map', <><MapMarker point={PLACE} /><MapMarker point={EVENT} /></>)

    fireEvent.pointerEnter(marker(), { pointerType: 'mouse' })
    await advance(OPEN_DELAY_MS)
    const place = screen.getByRole('dialog')
    expect(place).toHaveTextContent('Brama Wyżynna')
    expect(place).toHaveTextContent('Архитектура')
    expect(place).toHaveTextContent('Историческая городская брама.')
    expect(place).toHaveTextContent('Бесплатно')
    expect(place.querySelector('img')).toBeNull()
    expect(screen.getByRole('link', { name: 'Открыть место' })).toHaveAttribute('href', '/events/7')
    fireEvent.keyDown(document, { key: 'Escape' })

    fireEvent.pointerEnter(screen.getByRole('button', { name: markerLabel(EVENT) }), { pointerType: 'mouse' })
    await advance(OPEN_DELAY_MS)
    expect(screen.getByRole('img', { name: 'Концерт' })).toHaveClass('hover-preview-image')
    expect(screen.getByRole('img', { name: 'Концерт' })).toHaveAttribute('src', '/api/media/9.png')
  })

  it('keyboard: focus opens the preview after the same 2000 ms, Escape closes it and gives the focus back', async () => {
    renderAt('/map', <MapMarker point={PLACE} />)

    act(() => marker().focus())
    await advance(OPEN_DELAY_MS - 1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await advance(1)
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Открыть место' })).toHaveFocus()

    fireEvent.keyDown(document, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(marker()).toHaveFocus()
    await advance(OPEN_DELAY_MS * 2)       // the returned focus does not open it again
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('leaving the marker before 2000 ms cancels the preview', async () => {
    renderAt('/map', <MapMarker point={PLACE} />)

    fireEvent.pointerEnter(marker(), { pointerType: 'mouse' })
    await advance(1500)
    fireEvent.pointerLeave(marker(), { pointerType: 'mouse' })
    await advance(5000)

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('a mouse click opens the page of the place', async () => {
    renderAt('/map', <MapMarker point={PLACE} />)

    fireEvent.pointerDown(marker(), { pointerType: 'mouse' })
    fireEvent.click(marker())

    expect(screen.getByTestId('location')).toHaveTextContent('/events/7')
  })

  it('touch: the first tap opens the preview at once, the second tap opens the page', async () => {
    renderAt('/map', <MapMarker point={PLACE} />)

    fireEvent.pointerDown(marker(), { pointerType: 'touch' })
    fireEvent.click(marker())
    const dialog = screen.getByRole('dialog')
    expect(screen.queryByTestId('location')).not.toBeInTheDocument()

    fireEvent.click(dialog.querySelector('h1')!)
    expect(screen.getByTestId('location')).toHaveTextContent('/events/7')
  })

  it('touch: the preview can be closed without opening the page', async () => {
    renderAt('/map', <MapMarker point={PLACE} />)

    fireEvent.pointerDown(marker(), { pointerType: 'touch' })
    fireEvent.click(marker())
    fireEvent.click(screen.getByRole('button', { name: 'Закрыть предпросмотр' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.queryByTestId('location')).not.toBeInTheDocument()
  })
})
