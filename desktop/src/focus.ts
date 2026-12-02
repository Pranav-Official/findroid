import { useEffect } from 'react';

const selector =
  'summary, button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [data-focus][tabindex="0"]';
const arrows: Record<string, [number, number]> = {
  ArrowDown: [0, 1],
  ArrowUp: [0, -1],
  ArrowLeft: [-1, 0],
  ArrowRight: [1, 0],
};
const bounds = (el: HTMLElement) => el.getBoundingClientRect();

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
  const match = (selector: string) =>
    Array.from(scope.querySelectorAll<HTMLElement>(selector)).find(available);
  const element = id ? match(`[data-focus-id="${CSS.escape(id)}"]`) : undefined;
  const target = element ?? (fallback ? match('[data-initial]') : undefined);
  if (!target) return false;
  target.focus({ preventScroll: true });
  target.scrollIntoView({ block: 'nearest', inline: 'nearest' });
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
        (el) => el.tabIndex >= 0 && el.getClientRects().length && !el.closest('[inert]'),
      );
      if (!current || current === document.body || !scope.contains(current)) {
        event.preventDefault();
        if (!focusTarget()) candidates[0]?.focus();
        return;
      }

      const origin = bounds(current);
      const row = current.closest('[data-focus-row]');
      let target: HTMLElement | undefined;
      let best = Infinity;
      for (const candidate of candidates) {
        if (candidate === current || (row && dx && candidate.closest('[data-focus-row]') !== row)) continue;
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
      event.preventDefault();
      if (!target) return;
      target.focus({ preventScroll: true });
      target.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' });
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
