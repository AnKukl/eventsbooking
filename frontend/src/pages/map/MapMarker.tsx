import { createPortal } from 'react-dom'
import { useNavigate } from 'react-router-dom'
import { CATEGORY_LABEL, type MapPoint } from '../../api/map'
import { PreviewPanel, usePreviewTrigger } from '../../components/preview/HoverPreview'
import { when } from '../home/format'
import styles from './MapPage.module.css'

/** What a screen reader hears on a marker: "<title>, бесплатно", or the date of an event that is not free. */
export function markerLabel(point: MapPoint): string {
  if (point.isFree) return `${point.title}, бесплатно`
  return point.date ? `${point.title}, ${when(point.date)}` : point.title
}

/** Where a marker leads: a place and an event both have a page of their own. */
export const pageOf = (point: MapPoint) => `/events/${point.id}`

/**
 * A point of the map as a button. Mouse: 2 s over it opens the preview of design/pages/R-hover, leaving the preview
 * closes it after 200 ms, a click opens the page. Keyboard: focus opens the preview after the same 2 s, Escape closes
 * it, Enter opens the page. Touch: the first tap opens the preview, the second one opens the page.
 */
export function MapMarker({ point }: { point: MapPoint }) {
  const navigate = useNavigate()
  const open = () => navigate(pageOf(point))
  const preview = usePreviewTrigger({ onSecondTap: open })

  const meta = [
    point.kind === 'PLACE' ? 'Место' : 'Событие',
    point.category ? CATEGORY_LABEL[point.category] : null,
    point.date ? when(point.date) : null,
  ].filter(Boolean).join(' · ')

  return (
    <>
      <button
        type="button"
        className={`${styles.marker} ${point.isFree ? styles.markerFree : ''}`}
        aria-label={markerLabel(point)}
        {...preview.trigger}
        onClick={preview.onClick(open)}
      >
        <span className={styles.markerPin} aria-hidden="true" />
        {point.isFree && <span className={styles.markerLabel} aria-hidden="true">Бесплатно</span>}
      </button>
      {preview.open && createPortal(
        <PreviewPanel
          label={`Предпросмотр: ${point.title}`}
          photo={point.imageUrl}
          photoAlt={point.title}
          chip={point.isFree ? 'Бесплатно' : null}
          meta={meta}
          title={point.title}
          description={point.shortDescription}
          action={{ to: pageOf(point), text: point.kind === 'PLACE' ? 'Открыть место' : 'Открыть событие' }}
          focusAction={preview.byKeyboard}
          onEnter={preview.stayOpen}
          onLeave={preview.closeSoon}
          onClose={preview.close}
          onTap={preview.byTouch ? open : undefined}
          closeButton={preview.byTouch}
        />,
        document.body,
      )}
    </>
  )
}
