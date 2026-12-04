import { useEffect, useRef, useState, type CSSProperties, type FormEvent, type ReactNode } from 'react';
import { focusTarget } from './focus';
import { FittedTitle } from './FittedTitle';
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  ChevronLeft,
  ChevronRight,
  Clapperboard,
  Play,
  Plus,
  Star,
  X,
} from 'lucide-react';
import { call, episode, isVideo, message, resumeAt, seconds, type Item, type Session } from './model';

export function Brand() {
  return (
    <span className="brand">
      <svg className="brand-mark" viewBox="0 0 100 100" aria-hidden="true">
        <path
          fill="currentColor"
          fillRule="evenodd"
          d="M82.35,78.97c-4.21,8.45 -60.41,8.55 -64.66,0 -4.25,-8.55 23.66,-59.16 32.32,-59.16 8.66,0 36.55,50.69 32.34,59.16z M50.01,0c-13.24,0 -55.83,77.23 -49.34,90.28 6.49,13.04 92.25,12.89 98.68,0 6.43,-12.89 -36.1,-90.28 -49.34,-90.28z"
        />
        <circle cx="50" cy="65" r="8" fill="currentColor" />
      </svg>
      Findroid
    </span>
  );
}

export function Artwork({ src, className = '' }: { src?: string; className?: string }) {
  return (
    <div className={'art ' + className}>
      <Clapperboard aria-hidden="true" />
      {src && (
        <img
          src={src}
          alt=""
          loading="lazy"
          onError={(event) => {
            event.currentTarget.hidden = true;
          }}
        />
      )}
    </div>
  );
}

export function ArtworkCarousel({
  images,
  seed = '',
  className = '',
  intervalMs = 3800,
}: {
  images: string[];
  seed?: string;
  className?: string;
  intervalMs?: number;
}) {
  const [index, setIndex] = useState(0);
  const count = images.length;

  useEffect(() => {
    setIndex(0);
  }, [count]);

  useEffect(() => {
    if (count <= 1) return;
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    let hash = 0;
    for (let i = 0; i < seed.length; i++) hash = (hash * 31 + seed.charCodeAt(i)) | 0;
    const stagger = Math.abs(hash) % 1600;
    let intervalId: number | undefined;
    const timeoutId = window.setTimeout(() => {
      setIndex((prev) => (prev + 1) % count);
      intervalId = window.setInterval(() => {
        setIndex((prev) => (prev + 1) % count);
      }, intervalMs);
    }, intervalMs + stagger);
    return () => {
      window.clearTimeout(timeoutId);
      if (intervalId !== undefined) window.clearInterval(intervalId);
    };
  }, [count, seed, intervalMs]);

  const activeIndex = count > 0 ? index % count : 0;
  return (
    <div className={'art art-carousel ' + className}>
      <Clapperboard aria-hidden="true" />
      {images.map((src, i) => (
        <img
          key={src}
          src={src}
          alt=""
          loading="lazy"
          className={i === activeIndex ? 'is-active' : undefined}
          onError={(event) => {
            event.currentTarget.hidden = true;
          }}
        />
      ))}
      {count > 1 && (
        <div className="art-carousel-dots" aria-hidden="true">
          {images.slice(0, 6).map((_, i) => (
            <span key={i} className={i === activeIndex % Math.min(count, 6) ? 'is-active' : undefined} />
          ))}
        </div>
      )}
    </div>
  );
}

export function formatDuration(totalMinutes: number): string {
  const mins = Math.max(0, Math.round(totalMinutes));
  if (mins < 60) return `${mins}m`;
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  return m ? `${h}h ${String(m).padStart(2, '0')}m` : `${h}h`;
}

export function resumeProgress(item: Item): { percent: number; remaining?: string } | null {
  const totalSec = seconds(item.RunTimeTicks);
  const posSec = resumeAt(item);
  if (item.UserData?.Played && posSec <= 0) return null;
  const pct =
    item.UserData?.PlayedPercentage ??
    (totalSec > 0 && posSec > 0 ? (100 * posSec) / totalSec : 0);
  if (!(pct > 0 && pct < 99.5)) return null;
  const leftMin = totalSec > posSec ? Math.max(1, Math.round((totalSec - posSec) / 60)) : 0;
  return {
    percent: Math.min(100, Math.max(2, pct)),
    remaining: leftMin > 0 ? `${formatDuration(leftMin)} left` : undefined,
  };
}

export function Meta({ item }: { item: Item }) {
  const runtime = item.RunTimeTicks ? Math.round(seconds(item.RunTimeTicks) / 60) : 0;
  const parts = [
    episode(item),
    item.ProductionYear ? String(item.ProductionYear) : '',
    runtime > 0 ? formatDuration(runtime) : '',
    item.Genres?.slice(0, 2).join(' / ') ?? '',
  ].filter(Boolean);
  const rating =
    typeof item.CommunityRating === 'number' && item.CommunityRating > 0
      ? item.CommunityRating.toFixed(1)
      : '';
  if (!item.OfficialRating && !parts.length && !rating) return null;
  return (
    <div className="meta">
      {item.OfficialRating && <span className="meta-badge">{item.OfficialRating}</span>}
      {parts.map((label, i) => (
        <span className="meta-item" key={i}>
          {label}
        </span>
      ))}
      {rating && (
        <span className="meta-rating" aria-label={`Rated ${rating} out of 10`}>
          <Star aria-hidden="true" fill="currentColor" />
          {rating}
        </span>
      )}
    </div>
  );
}

export function Hero({
  item,
  children,
  compact = false,
  eyebrow,
  showProgress = false,
  backdrops,
}: {
  item: Item;
  children: ReactNode;
  compact?: boolean;
  eyebrow?: string;
  showProgress?: boolean;
  backdrops?: string[];
}) {
  const progress = showProgress ? resumeProgress(item) : null;
  const eyebrowText = [eyebrow, progress?.remaining].filter(Boolean).join(' · ');
  const slides = backdrops && backdrops.length > 0 ? backdrops : item.Backdrop ? [item.Backdrop] : [];
  const [slideIndex, setSlideIndex] = useState(0);

  useEffect(() => {
    setSlideIndex(0);
  }, [item.Id, slides.length]);

  useEffect(() => {
    if (slides.length <= 1) return;
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    const timer = window.setInterval(() => {
      setSlideIndex((prev) => (prev + 1) % slides.length);
    }, 6000);
    return () => window.clearInterval(timer);
  }, [slides.length]);

  const activeSlide = slides.length > 0 ? slideIndex % slides.length : 0;

  return (
    <section className={'hero' + (compact ? ' detail-hero' : ' home-hero')}>
      {slides.length > 1 ? (
        <div className="hero-backdrop-stack" aria-hidden="true">
          {slides.map((src, i) => (
            <div
              key={src}
              className={'hero-image hero-slide-backdrop' + (i === activeSlide ? ' is-active' : '')}
              style={{ '--backdrop': `url("${src.replaceAll('"', '%22')}")` } as CSSProperties}
            />
          ))}
        </div>
      ) : slides.length === 1 ? (
        <div
          className="hero-image"
          style={{ '--backdrop': `url("${slides[0].replaceAll('"', '%22')}")` } as CSSProperties}
        />
      ) : null}
      <div className="hero-foot">
        <div className="hero-copy">
          {eyebrowText && (
            <p className="hero-eyebrow">
              <span className="hero-eyebrow-dot" aria-hidden="true" />
              {eyebrowText}
            </p>
          )}
          <Meta item={item} />
          <FittedTitle text={item.Name} />
          {item.Overview && <p className="synopsis">{item.Overview}</p>}
          {progress && (
            <div className="hero-progress" aria-label={`${Math.round(progress.percent)}% watched`}>
              <div className="hero-progress-track">
                <i style={{ width: `${progress.percent}%` }} />
              </div>
            </div>
          )}
        </div>
        <div className="actions hero-actions" data-focus-row>
          {children}
        </div>
      </div>
    </section>
  );
}

export interface HeroSlide {
  item: Item;
  eyebrow: string;
}

const HERO_CAROUSEL_MS = 7500;

export function HeroCarousel({
  slides,
  paused = false,
  renderActions,
}: {
  slides: HeroSlide[];
  paused?: boolean;
  renderActions: (item: Item) => ReactNode;
}) {
  const [index, setIndex] = useState(0);
  const [hovered, setHovered] = useState(false);
  const [tick, setTick] = useState(0);
  const count = slides.length;
  const safeIndex = count > 0 ? index % count : 0;
  const current = slides[safeIndex];
  const isPaused = paused || hovered || count <= 1;

  useEffect(() => {
    setIndex((prev) => (count > 0 ? prev % count : 0));
  }, [count]);

  useEffect(() => {
    if (isPaused) return;
    const timer = window.setInterval(() => {
      setIndex((prev) => (prev + 1) % count);
      setTick((t) => t + 1);
    }, HERO_CAROUSEL_MS);
    return () => window.clearInterval(timer);
  }, [count, isPaused, tick]);

  if (!current) return null;

  const step = (delta: number) => {
    setIndex((prev) => (prev + delta + count) % count);
    setTick((t) => t + 1);
  };
  const jump = (next: number) => {
    setIndex(next);
    setTick((t) => t + 1);
  };

  return (
    <section
      className="hero home-hero hero-carousel"
      aria-roledescription="carousel"
      aria-label="Featured library highlights"
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
    >
      <div className="hero-backdrop-stack" aria-hidden="true">
        {slides.map((slide, i) => {
          const active = i === safeIndex;
          const img = slide.item.Backdrop || slide.item.Frame || slide.item.Poster;
          return (
            <div
              key={slide.item.Id}
              className={'hero-image hero-slide-backdrop' + (active ? ' is-active' : '')}
              style={
                img
                  ? ({ '--backdrop': `url("${img.replaceAll('"', '%22')}")` } as CSSProperties)
                  : undefined
              }
            />
          );
        })}
      </div>

      <div className="hero-foot">
        <div className="hero-copy hero-slide-copy" key={current.item.Id}>
          {current.eyebrow && (
            <p className="hero-eyebrow">
              <span className="hero-eyebrow-dot" aria-hidden="true" />
              {current.eyebrow}
            </p>
          )}
          <Meta item={current.item} />
          <FittedTitle text={current.item.Name} />
          {current.item.Overview && <p className="synopsis">{current.item.Overview}</p>}
        </div>
        <div className="actions hero-actions" data-focus-row>
          {renderActions(current.item)}
        </div>
      </div>

      {count > 1 && (
        <div className="hero-carousel-bar" data-paused={isPaused || undefined}>
          <div className="hero-carousel-dots" role="tablist" aria-label="Choose featured title">
            {slides.map((slide, i) => {
              const active = i === safeIndex;
              return (
                <button
                  key={slide.item.Id}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  aria-label={`Show ${slide.item.Name} (${i + 1} of ${count})`}
                  className={'hero-dot' + (active ? ' is-active' : '')}
                  onClick={() => jump(i)}
                >
                  {active && (
                    <span
                      key={`${safeIndex}-${tick}`}
                      className="hero-dot-fill"
                      style={{ '--carousel-ms': `${HERO_CAROUSEL_MS}ms` } as CSSProperties}
                    />
                  )}
                </button>
              );
            })}
          </div>
          <div className="hero-carousel-arrows">
            <button
              type="button"
              className="hero-arrow"
              aria-label="Previous featured title"
              onClick={() => step(-1)}
            >
              <ChevronLeft />
            </button>
            <button
              type="button"
              className="hero-arrow"
              aria-label="Next featured title"
              onClick={() => step(1)}
            >
              <ChevronRight />
            </button>
          </div>
        </div>
      )}
    </section>
  );
}

export function OpenTitle({
  item,
  onOpen,
  frame = false,
  focusId,
}: {
  item: Item;
  onOpen: () => void;
  frame?: boolean;
  focusId: string;
}) {
  const progress = item.UserData?.Played
    ? 100
    : (item.UserData?.PlayedPercentage ??
      (item.RunTimeTicks ? (100 * resumeAt(item)) / seconds(item.RunTimeTicks) : 0));
  return (
    <button className={'tile' + (frame ? ' frame' : '')} data-focus-id={focusId} onClick={onOpen}>
      <div className="tile-image">
        {item.Type === 'BoxSet' && item.CarouselPosters?.length ? (
          <ArtworkCarousel images={item.CarouselPosters} seed={item.Id} />
        ) : (
          <Artwork
            key={item.Poster || item.Frame}
            src={frame ? item.Frame || item.Poster : item.Poster || item.Frame}
          />
        )}
        {frame && progress > 0 && (
          <div className="tile-progress">
            <i style={{ width: `${Math.min(progress, 100)}%` }} />
          </div>
        )}
      </div>
      <span className="tile-title">{item.Name}</span>
      {(episode(item) || item.Role) && <span className="tile-meta">{item.Role ?? episode(item)}</span>}
    </button>
  );
}

export function Shelf({
  name,
  items,
  onOpen,
  frame,
}: {
  name: string;
  items: Item[];
  onOpen: (i: Item) => void;
  frame?: boolean;
}) {
  if (!items.length) return null;
  return (
    <section className="shelf">
      <h2>{name}</h2>
      <div className="shelf-track" data-focus-row>
        {items.map((item) => (
          <OpenTitle
            key={item.Id}
            item={item}
            frame={frame}
            focusId={name + ':' + item.Id}
            onOpen={() => onOpen(item)}
          />
        ))}
      </div>
    </section>
  );
}

export function Listing({
  items,
  onOpen,
  name = 'grid',
}: {
  items: Item[];
  onOpen: (i: Item) => void;
  name?: string;
}) {
  return (
    <div className="tiles">
      {items.map((item) => (
        <OpenTitle key={item.Id} focusId={name + ':' + item.Id} item={item} onOpen={() => onOpen(item)} />
      ))}
    </div>
  );
}

export function PlayButton({
  item,
  onClick,
  label,
  initial,
}: {
  item: Item;
  onClick: () => void;
  label?: string;
  initial?: boolean;
}) {
  return (
    <button
      className="pill primary"
      data-focus-id="play-title"
      data-initial={initial || undefined}
      onClick={onClick}
    >
      <Play fill="currentColor" />
      {label ?? (resumeAt(item) > 0 ? 'Resume' : isVideo(item) ? 'Play' : 'Browse episodes')}
    </button>
  );
}

export function StateMessage({
  title,
  body,
  action,
}: {
  title: string;
  body?: string;
  action?: ReactNode;
}) {
  return (
    <section className="state-message" role="status">
      <h2>{title}</h2>
      {body && <p>{body}</p>}
      {action}
    </section>
  );
}

export function Login({ onDone, onBack }: { onDone: (s: Session) => void; onBack?: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [address, setAddress] = useState('');
  const [code, setCode] = useState<{ id: string; code: string }>();
  const complete = useRef(onDone);
  complete.current = onDone;
  useEffect(() => {
    if (!code) return;
    focusTarget('quick-cancel');
    let current = true;
    let timer = 0;
    const poll = async () => {
      try {
        const session = await call<Session | null>('poll_quick_connect', { id: code.id });
        if (!current) return;
        if (session) complete.current(session);
        else timer = window.setTimeout(poll, 2200);
      } catch (e) {
        if (current) {
          setError(message(e));
          setCode(undefined);
        }
      }
    };
    timer = window.setTimeout(poll, 1600);
    return () => {
      current = false;
      clearTimeout(timer);
      void call('cancel_quick_connect', { id: code.id }).catch(() => {});
    };
  }, [code]);
  async function quickConnect() {
    if (!address.trim()) {
      setError('Enter your Jellyfin address to request a code.');
      return;
    }
    setError('');
    setBusy(true);
    try {
      setCode(await call<{ id: string; code: string }>('start_quick_connect', { address }));
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setError('');
    setBusy(true);
    try {
      onDone(
        await call<Session>('sign_in', {
          address: form.get('address'),
          username: form.get('username'),
          password: form.get('password'),
        }),
      );
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <main className="welcome" data-focus-scope="active">
      <div className="welcome-left">
        <Brand />
        <div>
          <h1>
            Your films.
            <br />
            Your big screen.
          </h1>
          <p>Connect to Jellyfin to watch your movies and shows.</p>
        </div>
      </div>
      <section className="welcome-connect">
        {onBack && (
          <button className="quiet back" onClick={onBack}>
            <ArrowLeft />
            Back
          </button>
        )}
        <h2>Connect a server</h2>
        {code ? (
          <div className="quick-connect">
            <p>Open Quick Connect in a signed-in Jellyfin app and enter this code.</p>
            <strong>{code.code}</strong>
            <button
              className="pill secondary"
              data-focus-id="quick-cancel"
              onClick={() => {
                setCode(undefined);
                requestAnimationFrame(() => focusTarget('server-address'));
              }}
            >
              Cancel
            </button>
          </div>
        ) : (
          <form onSubmit={submit}>
            <label>
              Jellyfin address
              <input
                data-initial
                data-focus-id="server-address"
                name="address"
                value={address}
                onChange={(e) => setAddress(e.target.value)}
                placeholder="http://192.168.1.10:8096"
                required
                autoCapitalize="off"
                autoCorrect="off"
              />
            </label>
            <label>
              Username
              <input name="username" required autoComplete="username" />
            </label>
            <label>
              Password
              <input name="password" type="password" autoComplete="current-password" />
            </label>
            {error && (
              <p className="error" role="alert">
                {error}
              </p>
            )}
            <button className="pill primary" disabled={busy}>
              {busy ? 'Connecting…' : 'Connect'}
              <ArrowRight />
            </button>
            <button
              type="button"
              className="pill secondary"
              disabled={busy}
              onClick={() => void quickConnect()}
            >
              Quick Connect
            </button>
          </form>
        )}
      </section>
    </main>
  );
}

export function ChoiceList({
  values,
  active,
  onChange,
}: {
  values: string[];
  active: string;
  onChange: (s: string) => void;
}) {
  return (
    <div className="choice-list" data-focus-row>
      {values.map((value) => (
        <button
          key={value}
          className="choice"
          aria-pressed={active === value}
          onClick={() => onChange(value)}
        >
          {value}
        </button>
      ))}
    </div>
  );
}

export function RowOrder({
  rows,
  hidden,
  onChange,
  onToggle,
}: {
  rows: string[];
  hidden: string[];
  onChange: (rows: string[]) => void;
  onToggle: (row: string) => void;
}) {
  function move(i: number, direction: number) {
    const next = [...rows];
    const target = i + direction;
    if (target < 0 || target >= next.length) return;
    [next[i], next[target]] = [next[target], next[i]];
    onChange(next);
  }
  return (
    <div className="settings-panel">
      <ul className="settings-list">
        {rows.map((row, i) => {
          const visible = !hidden.includes(row);
          return (
            <li key={row}>
              <button
                type="button"
                className="seerr-address-mode settings-switch-row"
                role="switch"
                aria-checked={visible}
                onClick={() => onToggle(row)}
              >
                <span className="settings-switch-copy">
                  <strong>{row}</strong>
                  <small>{visible ? 'Shown on Home' : 'Hidden from Home'}</small>
                </span>
                <span className="seerr-switch" aria-hidden="true">
                  <span />
                </span>
              </button>
              <div className="actions" data-focus-row>
                <button
                  className="icon-button"
                  aria-label={`Move ${row} up`}
                  disabled={!i}
                  onClick={() => move(i, -1)}
                >
                  <ArrowUp />
                </button>
                <button
                  className="icon-button"
                  aria-label={`Move ${row} down`}
                  disabled={i === rows.length - 1}
                  onClick={() => move(i, 1)}
                >
                  <ArrowDown />
                </button>
              </div>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

export function Keyboard({
  query,
  setQuery,
  close,
}: {
  query: string;
  setQuery: (s: string) => void;
  close: () => void;
}) {
  return (
    <section className="keyboard" aria-label="On-screen keyboard">
      {['QWERTYUIOP', 'ASDFGHJKL', 'ZXCVBNM', '1234567890'].map((row) => (
        <div key={row} data-focus-row>
          {[...row].map((key) => (
            <button
              data-focus-id={key === 'Q' ? 'keyboard-start' : undefined}
              key={key}
              onClick={() => setQuery(query + key.toLowerCase())}
            >
              {key}
            </button>
          ))}
        </div>
      ))}
      <div data-focus-row>
        <button onClick={() => setQuery(query.slice(0, -1))}>Delete</button>
        <button onClick={() => setQuery(query + ' ')}>Space</button>
        <button onClick={() => setQuery('')}>
          <X />
          Clear
        </button>
        <button className="primary" onClick={close}>
          Done
        </button>
      </div>
    </section>
  );
}

export function AddAccount({ action }: { action: () => void }) {
  return (
    <button className="pill primary" onClick={action}>
      <Plus />
      Add account
    </button>
  );
}
