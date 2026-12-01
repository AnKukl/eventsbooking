import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { EventPage } from './EventPage'
import { mockApi, renderAt } from '../../test/render'

afterEach(() => vi.unstubAllGlobals())

describe('the page of a place (PLACE)', () => {
  it('says it is free and needs no booking: no date, no seats, no booking or favourite button', async () => {
    mockApi({
      'GET /api/events/7': {
        body: { id: 7, kind: 'PLACE', title: 'Brama Wyżynna', category: 'ARCHITECTURE', isFree: true, bookedCount: 0,
          isFavorite: false, shortDescription: 'Историческая городская брама.', latitude: 54.35, longitude: 18.64 },
      },
      'GET /api/events/7/preview': { body: { id: 7, shortDescription: 'Историческая городская брама.', audienceFit: [], audienceNotFit: [], media: [] } },
      'GET /api/settings/booking': { body: { cancellationNoticeHours: 24 } },
      'GET /api/me': { status: 401 },
      'POST /api/auth/refresh': { status: 401 },
    })
    renderAt('/events/:id', <EventPage />, '/events/7')

    expect(await screen.findByRole('heading', { name: 'Brama Wyżynna' })).toBeInTheDocument()
    expect(screen.getByText('Архитектура')).toBeInTheDocument()
    expect(screen.getByText('Бесплатно')).toBeInTheDocument()
    expect(screen.getByText('Историческая городская брама.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'На карте' })).toHaveAttribute('href', '/map?event=7')
    expect(screen.queryByRole('link', { name: 'Забронировать' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /избранное/ })).not.toBeInTheDocument()
    expect(screen.queryByText(/Осталось/)).not.toBeInTheDocument()
  })
})
