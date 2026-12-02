import { useEffect } from 'react';

const selector =
  'summary, button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [data-focus][tabindex="0"]';
const HEADER_SELECTOR = 'header.navigation';
const arrows: Record<string, [number, number]> = {
  ArrowDown: [0, 1],
  ArrowUp: [0, -1],
  ArrowLeft: [-1, 0],
  ArrowRight: [1, 0],
};
const bounds = (el: HTMLElement) => el.getBoundingClientRect();

// Active per-container smooth scroll animations so rapid taps seamlessly retarget
const activeScrolls = new WeakMap<HTMLElement, number>();

function prefersReducedMotion(): boolean {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
}

function isScrollableAxis(styleVal: string, scrollSize: number, clientSize: number): boolean {
  return (styleVal === 'auto' || styleVal === 'scroll') && scrollSize > clientSize + 2;
}

function easeScrollContainer(
  container: HTMLElement,
  targetTop: number,
  targetLeft: number,
  durationMs = 195,
) {
  const maxTop = Math.max(0, container.scrollHeight - container.clientHeight);
  const maxLeft = Math.max(0, container.scrollWidth - container.clientWidth);
  const destTop = Math.max(0, Math.min(maxTop, targetTop));
  const destLeft = Math.max(0, Math.min(maxLeft, targetLeft));

  const startTop = container.scrollTop;
  const startLeft = container.scrollLeft;
  const deltaTop = destTop - startTop;
  const deltaLeft = destLeft - startLeft;

  if (Math.abs(deltaTop) < 1 && Math.abs(deltaLeft) < 1) return;

  const prev = activeScrolls.get(container);
  if (prev != null) cancelAnimationFrame(prev);

  if (prefersReducedMotion() || durationMs <= 0) {
    container.scrollTop = destTop;
    container.scrollLeft = destLeft;
    return;
  }

  const startTime = performance.now();
  const step = (now: number) => {
    const t = Math.min(1, (now - startTime) / durationMs);
    // Snappy cubic ease-out: fast start, smooth landing
    const eased = 1 - Math.pow(1 - t, 3);
    container.scrollTop = startTop + deltaTop * eased;
    container.scrollLeft = startLeft + deltaLeft * eased;
    if (t < 1) {
      activeScrolls.set(container, requestAnimationFrame(step));
    } else {
      activeScrolls.delete(container);
    }
  };
  activeScrolls.set(container, requestAnimationFrame(step));
}

export function easeScrollIntoView(target: HTMLElement, instant = false) {
  const header = document.querySelector<HTMLElement>(HEADER_SELECTOR);
  const headerBottom = header && !header.contains(target) ? header.getBoundingClientRect().bottom : 0;

  let parent = target.parentElement;
  while (parent && parent !== document.documentElement) {
    const cs = getComputedStyle(parent);
    const canY = isScrollableAxis(cs.overflowY, parent.scrollHeight, parent.clientHeight);
    const canX = isScrollableAxis(cs.overflowX, parent.scrollWidth, parent.clientWidth);

    if (canY || canX) {
      const pr = parent.getBoundingClientRect();
      const tr = target.getBoundingClientRect();
      let nextTop = parent.scrollTop;
      let nextLeft = parent.scrollLeft;

      if (canY) {
        const isMainContent = parent.classList.contains('content');
        const safeTop = isMainContent ? Math.max(pr.top, headerBottom) + 28 : pr.top + 24;
        const safeBottom = pr.bottom - (isMainContent ? 56 : 24);
        if (tr.top < safeTop) {
          nextTop = parent.scrollTop - (safeTop - tr.top);
          // Snap cleanly to top when the element is near the top of the page
          if (isMainContent && nextTop < 110) nextTop = 0;
        } else if (tr.bottom > safeBottom) {
          nextTop = parent.scrollTop + (tr.bottom - safeBottom);
        }
      }

      if (canX) {
        const padX = Math.min(56, Math.round(pr.width * 0.08));
        const safeLeft = pr.left + padX;
        const safeRight = pr.right - padX;
        if (tr.left < safeLeft) {
          nextLeft = parent.scrollLeft - (safeLeft - tr.left);
          if (nextLeft < 48) nextLeft = 0;
        } else if (tr.right > safeRight) {
          nextLeft = parent.scrollLeft + (tr.right - safeRight);
        }
      }

      if (nextTop !== parent.scrollTop || nextLeft !== parent.scrollLeft) {
        easeScrollContainer(parent, nextTop, nextLeft, instant ? 0 : 195);
      }
    }
    parent = parent.parentElement;
  }
}

function liveScope() {
  return (
    Array.from(document.querySelectorAll<HTMLElement>('[data-focus-scope="active"]')).at(-1) ??
    document.body
  );
}

export function focusTarget(id?: string, fallback = true) {
  const scope = liveScope();
  const available = (target: HTMLElement) =>
    target.getClientRects().length > 0 && !target.matches(':disabled') && !target.closest('[inert]');
  const match = (sel: string) =>
    Array.from(scope.querySelectorAll<HTMLElement>(sel)).find(available);
  const element = id ? match(`[data-focus-id="${CSS.escape(id)}"]`) : undefined;
  const target = element ?? (fallback ? match('[data-initial]') : undefined);
  if (!target) return false;
  target.focus({ preventScroll: true });
  easeScrollIntoView(target);
  return true;
}

export function enableRemoteFocusMode() {
  document.documentElement.dataset.remoteNav = '1';
}

export function moveFocus(direction: 'ArrowUp' | 'ArrowDown' | 'ArrowLeft' | 'ArrowRight') {
  enableRemoteFocusMode();
  const target = (document.activeElement as HTMLElement | null) ?? document.body;
  target.dispatchEvent(
    new KeyboardEvent('keydown', {
      key: direction,
      bubbles: true,
      cancelable: true,
    }),
  );
}

export function activateFocused() {
  enableRemoteFocusMode();
  const scope = liveScope();
  const active = document.activeElement as HTMLElement | null;
  if (
    !active ||
    active === document.body ||
    active === document.documentElement ||
    !scope.contains(active) ||
    active.closest('[inert]') ||
    active.getClientRects().length === 0
  ) {
    focusTarget();
    return;
  }
  if (
    active instanceof HTMLInputElement &&
    !['button', 'checkbox', 'radio', 'submit', 'reset'].includes(active.type)
  ) {
    active.focus();
    return;
  }
  active.click();
}

function pickBestCandidate(
  current: HTMLElement,
  origin: DOMRect,
  pool: HTMLElement[],
  dx: number,
  dy: number,
  row: Element | null,
): HTMLElement | undefined {
  let target: HTMLElement | undefined;
  let best = Infinity;
  for (const candidate of pool) {
    if (candidate === current) continue;
    const candidateRow = candidate.closest('[data-focus-row]');
    // Left/Right stay within a focus row; Up/Down always leave the current focus row
    if (row && dx && candidateRow !== row) continue;
    if (row && dy && candidateRow === row) continue;
    const r = bounds(candidate);
    const primary = dx
      ? dx * (r.left + r.width / 2 - origin.left - origin.width / 2)
      : dy * (r.top + r.height / 2 - origin.top - origin.height / 2);
    if (primary <= 6) continue;
    const perpendicular = dx
      ? Math.abs(r.top + r.height / 2 - origin.top - origin.height / 2)
      : Math.abs(r.left + r.width / 2 - origin.left - origin.width / 2);
    const aligned = dx
      ? r.top < origin.bottom && r.bottom > origin.top
      : r.left < origin.right && r.right > origin.left;
    const score = primary + perpendicular * (aligned ? 0.44 : 2.6) + (aligned ? 0 : 28);
    if (score < best) {
      best = score;
      target = candidate;
    }
  }
  return target;
}

function closestVerticalScroller(el: HTMLElement): HTMLElement | null {
  let p = el.parentElement;
  while (p && p !== document.body && p !== document.documentElement) {
    if (!p.hasAttribute('data-focus-row')) {
      const cs = getComputedStyle(p);
      if (isScrollableAxis(cs.overflowY, p.scrollHeight, p.clientHeight) && p.scrollHeight - p.clientHeight > 24) {
        return p;
      }
    }
    p = p.parentElement;
  }
  return null;
}

export function useRemote() {
  useEffect(() => {
    function clearRemoteMode() {
      if (document.documentElement.dataset.remoteNav) {
        delete document.documentElement.dataset.remoteNav;
      }
    }
    function navigate(event: KeyboardEvent) {
      const direction = arrows[event.key];
      if (!direction || event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return;
      const [dx, dy] = direction;
      const current = document.activeElement as HTMLElement | null;
      if (
        current instanceof HTMLInputElement &&
        dx &&
        !['button', 'checkbox', 'color'].includes(current.type)
      ) {
        const atSearchEdge =
          current.hasAttribute('data-remote-text') &&
          current.selectionStart === current.selectionEnd &&
          current.selectionStart === (dx === 1 ? current.value.length : 0);
        if (!atSearchEdge) return;
      }
      const scope = liveScope();
      const candidates = Array.from(scope.querySelectorAll<HTMLElement>(selector)).filter(
        (el) =>
          (el.tagName === 'SUMMARY' || el.tabIndex >= 0) &&
          el.getClientRects().length &&
          !el.closest('[inert]'),
      );
      if (!current || current === document.body || !scope.contains(current)) {
        event.preventDefault();
        if (!focusTarget()) candidates[0]?.focus();
        return;
      }

      const origin = bounds(current);
      const row = current.closest('[data-focus-row]');
      const header = scope.querySelector<HTMLElement>(HEADER_SELECTOR);
      const inHeader = !!(header && header.contains(current));
      const nonHeaderCandidates = header
        ? candidates.filter((el) => !header.contains(el))
        : candidates;
      const headerCandidates = header ? candidates.filter((el) => header.contains(el)) : [];

      const skipped = new Set<HTMLElement>();
      const pickNext = (): HTMLElement | undefined => {
        const availableNonHeader = nonHeaderCandidates.filter((el) => !skipped.has(el));
        const availableHeader = headerCandidates.filter((el) => !skipped.has(el));
        let candidate: HTMLElement | undefined;

        if (!inHeader) {
          // Stay inside a nested scrollable list (e.g. quality dropdown / modal list) until its edge is reached
          const scroller = dy !== 0 ? closestVerticalScroller(current) : null;
          if (scroller && !scroller.classList.contains('content')) {
            const insideScroller = availableNonHeader.filter((el) => scroller.contains(el));
            candidate = pickBestCandidate(current, origin, insideScroller, dx, dy, row);
          }

          // Always exhaust non-header page/list candidates BEFORE ever jumping up to the fixed top nav bar
          if (!candidate) {
            candidate = pickBestCandidate(current, origin, availableNonHeader, dx, dy, row);
          }

          // Only jump to the top nav bar when pressing Up and nothing remains above in the page/list
          if (!candidate && dy < 0 && availableHeader.length > 0) {
            candidate = pickBestCandidate(current, origin, availableHeader, dx, dy, null);
          }
        } else {
          if (dx !== 0) {
            candidate = pickBestCandidate(current, origin, availableHeader, dx, dy, row);
          } else if (dy > 0) {
            // Pressing Down from the fixed header should land on visible content below the header
            const headerBottom = header ? header.getBoundingClientRect().bottom : 0;
            const belowHeader = availableNonHeader.filter(
              (el) => bounds(el).bottom > headerBottom + 4,
            );
            candidate =
              pickBestCandidate(current, origin, belowHeader, dx, dy, null) ??
              pickBestCandidate(current, origin, availableNonHeader, dx, dy, null);
          }
        }
        return candidate;
      };

      event.preventDefault();
      let focused: HTMLElement | undefined;
      for (let attempt = 0; attempt < 8; attempt++) {
        const candidate = pickNext();
        if (!candidate) break;
        candidate.focus({ preventScroll: true });
        if (document.activeElement === candidate) {
          focused = candidate;
          break;
        }
        skipped.add(candidate);
      }

      if (!focused) {
        // If no focusable element exists further down/up, gently scroll the main page so non-focusable details remain readable
        if (dy !== 0 && !inHeader) {
          const scroller = closestVerticalScroller(current);
          if (scroller) {
            easeScrollContainer(
              scroller,
              scroller.scrollTop + dy * Math.round(scroller.clientHeight * 0.45),
              scroller.scrollLeft,
            );
          }
        }
        return;
      }
      easeScrollIntoView(focused);
    }
    window.addEventListener('keydown', navigate);
    window.addEventListener('pointermove', clearRemoteMode, { passive: true });
    return () => {
      window.removeEventListener('keydown', navigate);
      window.removeEventListener('pointermove', clearRemoteMode);
    };
  }, []);
}

export const isBackKey = (key: string) => key === 'Escape' || key === 'BrowserBack' || key === 'GoBack';
