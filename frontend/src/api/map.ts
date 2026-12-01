import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api } from './client'
import type { components } from './schema'

type MapPointResponse = components['schemas']['MapPointResponse']
/** The server always sends these (MapPointResponse); only category, imageUrl and date may be missing. */
export type MapPoint = MapPointResponse & Required<Pick<MapPointResponse, 'id' | 'kind' | 'title' | 'isFree' | 'latitude' | 'longitude'>>
export type PlaceCategory = NonNullable<MapPoint['category']>

/** The visible part of the map. */
export type Box = { minLat: number; minLng: number; maxLat: number; maxLng: number }

export const CATEGORY_LABEL: Record<PlaceCategory, string> = {
  VIEWPOINT: 'Смотровая площадка',
  FAIR: 'Ярмарка и рынок',
  ARCHITECTURE: 'Архитектура',
  CULTURE: 'Культура',
  OTHER: 'Другое',
}

/** Six decimals are about 10 cm: enough, and a box that moved by less is the same query. */
const round = (value: number) => Math.round(value * 1e6) / 1e6

export function pointsUrl(box: Box, freeOnly: boolean): string {
  const params = new URLSearchParams({
    minLat: String(round(box.minLat)), minLng: String(round(box.minLng)),
    maxLat: String(round(box.maxLat)), maxLng: String(round(box.maxLng)),
  })
  if (freeOnly) params.set('freeOnly', 'true')
  return `/api/map/points?${params}`
}

/**
 * Places and upcoming events inside the box. The server caches an answer for five minutes; the previous points stay on
 * the map while the next box loads, so markers do not blink when the map moves.
 */
export function useMapPoints(box: Box | null, freeOnly: boolean) {
  return useQuery({
    queryKey: ['map', box && pointsUrl(box, freeOnly)],
    queryFn: () => api<MapPoint[]>(pointsUrl(box!, freeOnly)),
    enabled: box !== null,
    staleTime: 5 * 60_000,
    placeholderData: keepPreviousData,
  })
}
