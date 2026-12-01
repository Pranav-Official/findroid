import { useEffect, useRef, useState } from 'react';
import { listen } from '@tauri-apps/api/event';
import { focusTarget } from './focus';
import {
  call,
  type ControllerPromptPreference,
  type ControllerStyle,
  type GamepadAction,
  type GamepadActionEvent,
  type GamepadStatus,
} from './model';

export const GAMEPAD_EVENT = 'findroid:gamepad';

export const emptyGamepadStatus: GamepadStatus = {
  available: true,
  enabled: true,
  active_id: null,
  active_style: null,
  controllers: [],
  error: null,
};

export function resolveControllerStyle(
  preference: ControllerPromptPreference | undefined,
  detected: ControllerStyle | null | undefined,
): ControllerStyle {
  if (preference === 'xbox' || preference === 'playstation') return preference;
  return detected ?? 'xbox';
}

function stepRangeInput(input: HTMLInputElement, delta: -1 | 1): boolean {
  const min = input.min === '' ? 0 : Number(input.min);
  const max = input.max === '' ? 100 : Number(input.max);
  const stepAttr = input.step && input.step !== 'any' ? Number(input.step) : (max - min) / 20;
  const step = Number.isFinite(stepAttr) && stepAttr > 0 ? stepAttr : 1;
  const current = Number(input.value);
  if (!Number.isFinite(current)) return false;
  const next = Math.min(max, Math.max(min, Number((current + delta * step).toFixed(4))));
  if (next === current) return true;
  const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
  if (setter) setter.call(input, String(next));
  else input.value = String(next);
  input.dispatchEvent(new Event('input', { bubbles: true }));
  input.dispatchEvent(new Event('change', { bubbles: true }));
  return true;
}

function dispatchKey(key: string, repeat = false) {
  const target = (document.activeElement as HTMLElement | null) ?? document.body;
  target.dispatchEvent(
    new KeyboardEvent('keydown', {
      key,
      bubbles: true,
      cancelable: true,
      repeat,
    }),
  );
}

function activeScope(): HTMLElement {
  return (
    Array.from(document.querySelectorAll<HTMLElement>('[data-focus-scope="active"]')).at(-1) ??
    document.body
  );
}

function activateFocusedElement() {
  const scope = activeScope();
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

export interface GlobalGamepadHandlers {
  onPrevTab: () => void;
  onNextTab: () => void;
  onSearch: () => void;
  onSettings: () => void;
  onFullscreen: () => void;
  onScroll: (direction: -1 | 1) => void;
}

export function useGamepadAction(handler: (event: GamepadActionEvent) => boolean | void) {
  const latest = useRef(handler);
  latest.current = handler;
  useEffect(() => {
    const listener = (event: Event) => {
      const detail = (event as CustomEvent<GamepadActionEvent>).detail;
      if (!detail) return;
      if (latest.current(detail) === true) {
        event.preventDefault();
      }
    };
    window.addEventListener(GAMEPAD_EVENT, listener);
    return () => window.removeEventListener(GAMEPAD_EVENT, listener);
  }, []);
}

export function useGamepad(enabled: boolean, handlers: GlobalGamepadHandlers) {
  const [status, setStatus] = useState<GamepadStatus>(emptyGamepadStatus);
  const [lastStyle, setLastStyle] = useState<ControllerStyle | null>(null);
  const handlersRef = useRef(handlers);
  handlersRef.current = handlers;

  useEffect(() => {
    let live = true;
    void call<GamepadStatus>('gamepad_status')
      .then((snapshot) => {
        if (live) {
          setStatus(snapshot);
          if (snapshot.active_style) setLastStyle(snapshot.active_style);
        }
      })
      .catch(() => {});

    let unlistenStatus: (() => void) | undefined;
    void listen<GamepadStatus>('gamepad:status', (event) => {
      if (!live) return;
      setStatus(event.payload);
      if (event.payload.active_style) setLastStyle(event.payload.active_style);
    }).then((unsub) => {
      if (live) unlistenStatus = unsub;
      else unsub();
    });

    return () => {
      live = false;
      unlistenStatus?.();
    };
  }, []);

  useEffect(() => {
    if (!enabled) return;
    let live = true;
    let unlistenAction: (() => void) | undefined;

    const handleAction = (payload: GamepadActionEvent) => {
      setLastStyle(payload.style);
      const custom = new CustomEvent<GamepadActionEvent>(GAMEPAD_EVENT, {
        detail: payload,
        cancelable: true,
      });
      if (!window.dispatchEvent(custom)) {
        return;
      }

      const directionKeys: Partial<Record<GamepadAction, string>> = {
        up: 'ArrowUp',
        down: 'ArrowDown',
        left: 'ArrowLeft',
        right: 'ArrowRight',
      };
      const arrow = directionKeys[payload.action];
      if (arrow) {
        const active = document.activeElement;
        if (
          active instanceof HTMLInputElement &&
          active.type === 'range' &&
          (payload.action === 'left' || payload.action === 'right')
        ) {
          stepRangeInput(active, payload.action === 'right' ? 1 : -1);
          return;
        }
        dispatchKey(arrow, payload.repeat);
        return;
      }

      switch (payload.action) {
        case 'confirm':
          activateFocusedElement();
          break;
        case 'back':
          dispatchKey('Escape');
          break;
        case 'prev_tab':
          handlersRef.current.onPrevTab();
          break;
        case 'next_tab':
          handlersRef.current.onNextTab();
          break;
        case 'secondary':
          handlersRef.current.onSearch();
          break;
        case 'tertiary':
        case 'fullscreen':
          handlersRef.current.onFullscreen();
          break;
        case 'menu':
          handlersRef.current.onSettings();
          break;
        case 'page_up':
          handlersRef.current.onScroll(-1);
          break;
        case 'page_down':
          handlersRef.current.onScroll(1);
          break;
      }
    };

    void listen<GamepadActionEvent>('gamepad:action', (event) => {
      if (live) handleAction(event.payload);
    }).then((unsub) => {
      if (live) unlistenAction = unsub;
      else unsub();
    });

    return () => {
      live = false;
      unlistenAction?.();
    };
  }, [enabled]);

  return {
    status,
    connected: status.controllers.length > 0,
    detectedStyle: status.active_style ?? lastStyle,
  };
}
