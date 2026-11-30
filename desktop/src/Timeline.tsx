import { useRef, useState, type PointerEvent } from 'react';
import { time } from './model';

export function Timeline({
  position,
  duration,
  seek,
  onScrubbingChange,
}: {
  position: number;
  duration: number;
  seek: (position: number) => void;
  onScrubbingChange: (scrubbing: boolean) => void;
}) {
  const pointer = useRef<number>(null);
  const [preview, setPreview] = useState<number>();
  const enabled = Number.isFinite(duration) && duration > 0;
  const shown = enabled ? Math.min(duration, Math.max(0, preview ?? position)) : 0;

  function pointerTime(event: PointerEvent<HTMLInputElement>) {
    const rail = event.currentTarget.getBoundingClientRect();
    const fraction = (event.clientX - rail.left) / Math.max(rail.width, 1);
    return Math.round(Math.max(0, Math.min(1, fraction)) * duration);
  }

  function resetScrub() {
    if (pointer.current == null) return;
    pointer.current = null;
    setPreview(undefined);
    onScrubbingChange(false);
  }

  return (
    <div className="timeline">
      <time>{time(shown)}</time>
      <input
        aria-label="Playback position"
        aria-valuetext={time(shown) + ' of ' + time(duration)}
        type="range"
        min={0}
        max={enabled ? duration : 1}
        step={1}
        value={shown}
        disabled={!enabled}
        onChange={(event) => {
          if (pointer.current == null) seek(Number(event.target.value));
        }}
        onPointerDown={(event) => {
          if (!enabled || event.button !== 0 || pointer.current != null) return;
          event.preventDefault();
          event.currentTarget.focus({ preventScroll: true });
          event.currentTarget.setPointerCapture(event.pointerId);
          pointer.current = event.pointerId;
          onScrubbingChange(true);
          setPreview(pointerTime(event));
        }}
        onPointerMove={(event) => {
          if (pointer.current === event.pointerId) setPreview(pointerTime(event));
        }}
        onPointerUp={(event) => {
          if (pointer.current !== event.pointerId) return;
          seek(pointerTime(event));
          resetScrub();
        }}
        onPointerCancel={resetScrub}
        onLostPointerCapture={resetScrub}
      />
      <time>{time(duration)}</time>
    </div>
  );
}
