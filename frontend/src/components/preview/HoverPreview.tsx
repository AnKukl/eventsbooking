import { type FocusEvent, type MouseEvent, type PointerEvent, type ReactNode, useCallback, useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { Link } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import type { EventItem } from '../../api/events'
import { useFavorite } from '../../api/favorites'
import { prefetchPreview, usePreview } from '../../api/preview'
import { price, when } from '../../pages/home/format'
import styles from './HoverPreview.module.css'

/** design/README.md: opens after 2 s of hover (not 3 s as the board title still says), closes 200 ms after leaving. */
export const OPEN_DELAY_MS = 2000
export const CLOSE_DELAY_MS = 200

/** Phones and tablets have no hover. */
function canHover(): boolean {
  return typeof window.matchMedia !== 'function' || window.matchMedia('(hover: hover)').matches
}

type TriggerOptions = {
  /** an opening was scheduled: a good moment to start loading what the preview shows */
  onSchedule?: () => void
  /**
   * Touch: without it a tap never opens the preview (it follows the card's link). With it the first tap opens the
   * preview at once and a second tap (on the trigger or on the preview) calls it.
   */
  onSecondTap?: () => void
}

/**
 * When the preview of design/pages/R-hover opens and closes. Mouse: 2 s on the trigger opens it, leaving the preview
 * closes it after 200 ms. Keyboard: focus on the trigger opens it after the same delay, Escape closes it and returns the
 * focus. Touch: see {@link TriggerOptions.onSecondTap}. Spread `trigger` on the element that triggers it.
 */
export function usePreviewTrigger({ onSchedule, onSecondTap }: TriggerOptions = {}) {
  const [open, setOpen] = useState(false)
  const [byTouch, setByTouch] = useState(false)
  const openTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  const closeTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  const returnFocus = useRef<HTMLElement | null>(null)
  /** set while we hand the focus back after closing, so that this focus does not schedule the preview again */
  const restoring = useRef(false)
  /** keyboard users get the focus on the main action; a mouse open focuses the dialog itself (no focus ring) */
  const byKeyboard = useRef(false)
  /** the pointer of the press that ends in the coming click */
  const pressedWith = useRef<string>('')

  const cancel = useCallback(() => {
    clearTimeout(openTimer.current)
    clearTimeout(closeTimer.current)
  }, [])

  useEffect(() => cancel, [cancel])

  const schedule = useCallback(() => {
    cancel()
    onSchedule?.()
    openTimer.current = setTimeout(() => setOpen(true), OPEN_DELAY_MS)
  }, [cancel, onSchedule])

  const close = useCallback(() => {
    cancel()
    setOpen(false)
    setByTouch(false)
    restoring.current = true
    returnFocus.current?.focus()
    restoring.current = false
    returnFocus.current = null
  }, [cancel])

  const closeSoon = useCallback(() => {
    clearTimeout(openTimer.current)
    clearTimeout(closeTimer.current)
    closeTimer.current = setTimeout(() => setOpen(false), CLOSE_DELAY_MS)
  }, [])

  const stayOpen = useCallback(() => clearTimeout(closeTimer.current), [])

  useEffect(() => {
    if (!open) return
    const onKey = (key: KeyboardEvent) => key.key === 'Escape' && close()
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [open, close])

  /** a touch tap: the first one opens the preview, the next one is the "second tap" */
  const tap = useCallback(() => {
    if (open) {
      onSecondTap?.()
      return
    }
    cancel()
    onSchedule?.()
    byKeyboard.current = false
    setByTouch(true)
    setOpen(true)
  }, [open, cancel, onSchedule, onSecondTap])

  const trigger = {
    onPointerDown: (e: PointerEvent) => {
      pressedWith.current = e.pointerType
    },
    onPointerEnter: (e: PointerEvent) => {
      if (e.pointerType === 'touch' || !canHover()) return
      byKeyboard.current = false
      schedule()
    },
    onPointerLeave: (e: PointerEvent) => {
      if (e.pointerType === 'touch') return
      if (!open) cancel()
    },
    onFocus: (e: FocusEvent<HTMLElement>) => {
      if (open || restoring.current) return
      // a tap focuses the button too; that focus is not a keyboard user arriving
      if (pressedWith.current === 'touch') return
      returnFocus.current = e.target
      byKeyboard.current = true
      schedule()
    },
    onBlur: (e: FocusEvent<HTMLElement>) => {
      // focus moving within the trigger keeps the timer; leaving it before it fires cancels it
      if (!open && !e.currentTarget.contains(e.relatedTarget as Node | null)) cancel()
    },
  }

  /**
   * For a trigger that is itself a button (a map marker): a touch tap goes through {@link tap}; a mouse click or Enter
   * calls `onActivate`.
   */
  const onClick = (onActivate: () => void) => (e: MouseEvent) => {
    const touch = pressedWith.current === 'touch'
    pressedWith.current = ''
    if (touch && onSecondTap) {
      e.preventDefault()
      tap()
    } else {
      cancel()
      onActivate()
    }
  }

  return { open, byTouch, byKeyboard: byKeyboard.current, trigger, onClick, close, closeSoon, stayOpen, tap }
}

/** The full-screen preview of a card (design/pages/R-hover). Spread `trigger` on the card; render `overlay` anywhere. */
export function useHoverPreview(event: EventItem) {
  const client = useQueryClient()
  const onSchedule = useCallback(() => void prefetchPreview(client, event.id!), [client, event.id])
  const preview = usePreviewTrigger({ onSchedule })

  const overlay = preview.open
    ? createPortal(
        <EventPreview
          event={event}
          focusAction={preview.byKeyboard}
          onEnter={preview.stayOpen}
          onLeave={preview.closeSoon}
          onClose={preview.close}
        />,
        document.body,
      )
    : null

  return { trigger: preview.trigger, overlay, open: preview.open }
}

function EventPreview({ event, focusAction, onEnter, onLeave, onClose }: {
  event: EventItem
  focusAction: boolean
  onEnter: () => void
  onLeave: () => void
  onClose: () => void
}) {
  const preview = usePreview(event.id!, true)
  const { toggle, ready } = useFavorite()
  const fit = preview.data?.audienceFit ?? []
  const notFit = preview.data?.audienceNotFit ?? []

  return (
    <PreviewPanel
      label={`Предпросмотр: ${event.title}`}
      photo={preview.data?.media?.[0]?.url ?? event.coverUrl}
      photoAlt={preview.data?.media?.[0]?.alt ?? event.title ?? ''}
      chip={price(event)}
      meta={[when(event.startsAt!), event.venue].filter(Boolean).join(' · ')}
      title={event.title ?? ''}
      description={preview.data?.shortDescription || event.shortDescription}
      focusAction={focusAction}
      onEnter={onEnter}
      onLeave={onLeave}
      onClose={onClose}
      action={{ to: `/events/${event.id}`, text: 'Открыть событие' }}
      details={(fit.length > 0 || notFit.length > 0) && (
        <div className={styles.audience}>
          {fit.length > 0 && (
            <div className={styles.block}>
              <span className={styles.label}>Для кого подойдёт</span>
              <ul className={styles.list}>{fit.map((item) => <li key={item}>{item}</li>)}</ul>
            </div>
          )}
          {notFit.length > 0 && (
            <div className={styles.block}>
              <span className={styles.label}>Не подойдёт</span>
              <ul className={styles.list}>{notFit.map((item) => <li key={item}>{item}</li>)}</ul>
            </div>
          )}
        </div>
      )}
      buttons={
        <button
          type="button"
          className={styles.favorite}
          aria-pressed={Boolean(event.isFavorite)}
          disabled={!ready}
          onClick={() => toggle(event)}
        >
          {event.isFavorite ? '♥ В избранном' : '♡ В избранное'}
        </button>
      }
    />
  )
}

/**
 * The look of design/pages/R-hover, variant A: the photo over the whole screen (or a placeholder in the page colours
 * when there is none), the lower part blurred, the text on the blur. `details` go under the description, `buttons` next
 * to the main action.
 */
export function PreviewPanel({
  label, photo, photoAlt, chip, meta, title, description, action, focusAction, onEnter, onLeave, onClose, onTap,
  closeButton, details, buttons,
}: {
  label: string
  photo?: string | null
  photoAlt?: string
  chip?: string | null
  meta?: string
  title: string
  description?: string | null
  action: { to: string; text: string }
  focusAction: boolean
  onEnter: () => void
  onLeave: () => void
  onClose: () => void
  /** a tap on the preview outside its buttons (touch: the "second tap") */
  onTap?: () => void
  /** touch has no Escape and no pointer to move away: show a close button */
  closeButton?: boolean
  details?: ReactNode
  buttons?: ReactNode
}) {
  const openButton = useRef<HTMLAnchorElement>(null)
  const dialog = useRef<HTMLDivElement>(null)

  useEffect(() => {
    ;(focusAction ? openButton.current : dialog.current)?.focus({ preventScroll: true })
  }, [focusAction])

  return (
    <div
      ref={dialog}
      tabIndex={-1}
      className={styles.overlay}
      role="dialog"
      aria-modal="true"
      aria-label={label}
      onPointerEnter={onEnter}
      onPointerLeave={(e) => e.pointerType !== 'touch' && onLeave()}
      onClick={(e) => {
        const target = e.target as HTMLElement
        if (target.closest('a, button')) return
        if (onTap) onTap()
        else if (e.target === e.currentTarget) onClose()
      }}
    >
      {photo
        ? <img className="hover-preview-image" src={photo} alt={photoAlt ?? title} />
        : <div className={styles.placeholder} aria-hidden="true" />}
      <div className="hover-preview-fade" onClick={onTap ? undefined : onClose} />
      {chip && <span className={`price-chip ${styles.chip}`}>{chip}</span>}
      {closeButton && (
        <button type="button" className={styles.close} onClick={onClose} aria-label="Закрыть предпросмотр">×</button>
      )}

      <div className={styles.content}>
        {meta && <span className={styles.meta}>{meta}</span>}
        <h1 className={styles.title}>{title}</h1>
        {description && <p className={styles.description}>{description}</p>}
        {details}
        <div className={styles.actions}>
          <Link ref={openButton} to={action.to} className={styles.open}>
            {action.text}
          </Link>
          {buttons}
        </div>
      </div>
    </div>
  )
}
