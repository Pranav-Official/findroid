import { useMemo, useRef, useState, type CSSProperties, type PointerEvent } from 'react';
import { time, type Chapter, type Trickplay } from './model';

function trickplayStyle(trickplay: Trickplay, atSeconds: number): CSSProperties {
  const ms = Math.max(0, atSeconds * 1000);
  const index = Math.min(
    Math.max(0, trickplay.thumbnailCount - 1),
    Math.floor(ms / Math.max(1, trickplay.interval)),
  );
  const perTile = trickplay.tileWidth * trickplay.tileHeight;
  const tileIndex = Math.floor(index / perTile);
  const offsetInTile = index % perTile;
  const col = offsetInTile % trickplay.tileWidth;
  const row = Math.floor(offsetInTile / trickplay.tileWidth);
  const posX = trickplay.tileWidth > 1 ? (col / (trickplay.tileWidth - 1)) * 100 : 0;
  const posY = trickplay.tileHeight > 1 ? (row / (trickplay.tileHeight - 1)) * 100 : 0;
  const url = trickplay.urlTemplate.replace('{index}', String(tileIndex));
  return {
    backgroundImage: `url("${url}")`,
    backgroundSize: `${trickplay.tileWidth * 100}% ${trickplay.tileHeight * 100}%`,
    backgroundPosition: `${posX}% ${posY}%`,
    aspectRatio: `${trickplay.width} / ${trickplay.height}`,
  };
}

export function Timeline({
  position,
  duration,
  seek,
  onScrubbingChange,
  chapters = [],
  trickplay = null,
}: {
  position: number;
  duration: number;
  seek: (position: number) => void;
  onScrubbingChange: (scrubbing: boolean) => void;
  chapters?: Chapter[];
  trickplay?: Trickplay | null;
}) {
  const pointer = useRef<number>(null);
  const [preview, setPreview] = useState<number>();
  const [hoverTime, setHoverTime] = useState<number>();
  const enabled = Number.isFinite(duration) && duration > 0;
  const shown = enabled ? Math.min(duration, Math.max(0, preview ?? position)) : 0;
  const inspectTime = preview ?? hoverTime;

  const visibleChapters = useMemo(
    () =>
      enabled
        ? chapters.filter((c) => Number.isFinite(c.start) && c.start > 1 && c.start < duration - 1)
        : [],
    [chapters, duration, enabled],
  );

  const activeChapter = useMemo(() => {
    if (inspectTime == null || !chapters.length) return '';
    let match = '';
    for (const c of chapters) {
      if (c.start <= inspectTime) match = c.name;
      else break;
    }
    return match;
  }, [chapters, inspectTime]);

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

  const previewFraction =
    enabled && inspectTime != null
      ? Math.max(0.08, Math.min(0.92, inspectTime / Math.max(duration, 1)))
      : 0;

  return (
    <div className="timeline">
      <time>{time(shown)}</time>
      <div className="timeline-track">
        {enabled && inspectTime != null && (trickplay || activeChapter || preview != null) && (
          <div
            className="timeline-preview"
            style={{ left: `${previewFraction * 100}%` }}
            aria-hidden="true"
          >
            {trickplay && (
              <div className="timeline-preview-frame" style={trickplayStyle(trickplay, inspectTime)} />
            )}
            <div className="timeline-preview-meta">
              {activeChapter && <span className="timeline-preview-chapter">{activeChapter}</span>}
              <strong>{time(inspectTime)}</strong>
            </div>
          </div>
        )}
        {visibleChapters.length > 0 && (
          <div className="timeline-chapters" aria-hidden="true">
            {visibleChapters.map((c, idx) => (
              <span
                key={`${c.start}-${idx}`}
                className="timeline-chapter-tick"
                style={{ left: `${(c.start / duration) * 100}%` }}
              />
            ))}
          </div>
        )}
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
            if (!enabled) return;
            const at = pointerTime(event);
            if (pointer.current === event.pointerId) setPreview(at);
            else setHoverTime(at);
          }}
          onPointerLeave={() => {
            if (pointer.current == null) setHoverTime(undefined);
          }}
          onPointerUp={(event) => {
            if (pointer.current !== event.pointerId) return;
            seek(pointerTime(event));
            resetScrub();
          }}
          onPointerCancel={resetScrub}
          onLostPointerCapture={resetScrub}
        />
      </div>
      <time>{time(duration)}</time>
    </div>
  );
}
