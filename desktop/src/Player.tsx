import { useEffect, useRef, useState } from 'react';
import { listen } from '@tauri-apps/api/event';
import type Hls from 'hls.js';
import {
  ArrowLeft,
  Captions,
  Cast,
  FastForward,
  Maximize,
  Minus,
  Pause,
  Play,
  Plus,
  Rewind,
  RotateCcw,
  Settings2,
  SkipForward,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import { captionCss } from './Settings';
import { FittedTitle } from './FittedTitle';
import { Timeline } from './Timeline';
import { Artwork, ChoiceList, StateMessage } from './Theater';
import { GamepadBar, type ControlHint } from './GamepadBar';
import { useGamepadAction } from './gamepad';
import { activateFocused, focusTarget, isBackKey, moveFocus } from './focus';
import type { LocalPlaybackSnapshot } from './ConnectSheet';
import {
  call,
  episode,
  message,
  qualityLabel,
  qualityOptions,
  resumeAt,
  seconds,
  type ControllerStyle,
  type IncomingCommand,
  type IncomingPlaystate,
  type Item,
  type Preferences,
  type Stream,
} from './model';

export interface Playing {
  item: Item;
  offline?: boolean;
  start?: boolean;
  position?: number;
  audio?: number;
  subtitle?: number;
  next?: Item;
}
type Option = 'Quality' | 'Audio' | 'Subtitles' | 'Speed';

type VttCue = { start: number; end: number; text: string };

function parseVttTimestamp(raw: string): number {
  const clean = raw.trim().replace(',', '.');
  const parts = clean.split(':').map(Number);
  if (parts.some((n) => !Number.isFinite(n))) return NaN;
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  return NaN;
}

function parseVtt(raw: string): VttCue[] {
  const cues: VttCue[] = [];
  const blocks = raw.replace(/\r\n?/g, '\n').split(/\n{2,}/);
  for (const block of blocks) {
    const lines = block.split('\n').map((l) => l.trimEnd());
    const timeIdx = lines.findIndex((l) => l.includes('-->'));
    if (timeIdx === -1) continue;
    const [startRaw, rest] = lines[timeIdx].split('-->');
    if (!startRaw || !rest) continue;
    const endRaw = rest.trim().split(/\s+/)[0];
    const start = parseVttTimestamp(startRaw);
    const end = parseVttTimestamp(endRaw);
    if (!Number.isFinite(start) || !Number.isFinite(end)) continue;
    const body = lines
      .slice(timeIdx + 1)
      .join('\n')
      .replace(/\{\\[^}]*\}/g, '')
      .replace(/<[^>]*>/g, '')
      .trim();
    if (body) cues.push({ start, end, text: body });
  }
  return cues;
}

const originalCueTimes = new WeakMap<TextTrackCue, { start: number; end: number }>();

function applyCueOffset(track: TextTrack, offsetSeconds: number) {
  const cues = track.cues;
  if (!cues) return;
  for (const cue of Array.from(cues)) {
    let orig = originalCueTimes.get(cue);
    if (!orig) {
      orig = { start: cue.startTime, end: cue.endTime };
      originalCueTimes.set(cue, orig);
    }
    const nextStart = Math.max(0, orig.start + offsetSeconds);
    const nextEnd = Math.max(nextStart + 0.05, orig.end + offsetSeconds);
    if (Math.abs(cue.startTime - nextStart) > 0.001) cue.startTime = nextStart;
    if (Math.abs(cue.endTime - nextEnd) > 0.001) cue.endTime = nextEnd;
  }
}

export function Player({
  playing,
  preferences,
  close,
  next,
  fullscreen,
  gamepadBar,
  onOpenConnect,
  hasConnectDevices = false,
}: {
  playing: Playing;
  preferences: Preferences;
  close: () => void;
  next: (item: Item) => void;
  fullscreen: () => void;
  gamepadBar?: { show: boolean; style: ControllerStyle };
  onOpenConnect?: (snapshot: LocalPlaybackSnapshot) => void;
  hasConnectDevices?: boolean;
}) {
  const { item, offline } = playing;
  const video = useRef<HTMLVideoElement>(null);
  const player = useRef<HTMLElement>(null);
  const position = useRef(
    playing.position != null ? playing.position : playing.start ? 0 : resumeAt(item),
  );
  const wantPlay = useRef(true);
  const ready = useRef(false);
  const sourceIdRef = useRef<string | undefined>(undefined);
  const [stream, setStream] = useState<Stream>();
  const [vttCues, setVttCues] = useState<VttCue[]>([]);
  const [selectedQuality, setQuality] = useState(preferences.quality);
  const [audio, setAudio] = useState<number | undefined>(playing.audio);
  const [subtitle, setSubtitle] = useState<number | undefined>(playing.subtitle);
  const [burn, setBurn] = useState<number>();
  const [subtitleOffset, setSubtitleOffset] = useState(0);
  const [syncBadge, setSyncBadge] = useState('');
  const syncBadgeTimer = useRef<number>(0);
  const [upNextDismissed, setUpNextDismissed] = useState(false);
  const [fallback, setFallback] = useState<'stream' | 'compatible'>();
  const [retry, setRetry] = useState(0);
  const [speed, setSpeed] = useState(1);
  const [mediaTime, setMediaTime] = useState(position.current);
  const [duration, setDuration] = useState(seconds(item.RunTimeTicks));
  const [paused, setPaused] = useState(false);
  const [muted, setMuted] = useState(false);
  const [volume, setVolume] = useState(1);
  const saveOnExit = useRef<() => Promise<unknown>>(async () => {});
  const exiting = useRef(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [options, setOptions] = useState<Option>();
  const [controls, setControls] = useState(true);
  const [scrubbing, setScrubbing] = useState(false);
  const [text, setText] = useState('');
  const [nativeTracks, setNativeTracks] = useState<{ index: number; label: string }[]>([]);
  const [nativeSelected, setNativeSelected] = useState<number>();
  const lastInput = useRef(Date.now());
  const optionButton = useRef('player-quality');

  useEffect(() => {
    const el = video.current!;
    let cancelled = false;
    setLoading(true);
    setError('');
    setStream(undefined);
    setText('');
    setNativeTracks([]);
    ready.current = false;
    let hls: Hls | undefined;
    let selected: Stream | undefined;
    let started = false;
    let failedOnce = false;
    let reports: Promise<unknown> = Promise.resolve();
    let stopped = false;
    const report = (phase: string) => {
      if (!selected || stopped) return reports;
      if (phase === 'stop') stopped = true;
      const payload = {
        id: item.Id,
        phase,
        position: position.current,
        paused: el.paused,
        source: selected.source ?? null,
        playSession: selected.session ?? null,
        method: selected.method,
        offline: !!offline,
      };
      reports = reports.catch(() => {}).then(() => call('report', payload));
      return reports.catch(() => {});
    };
    saveOnExit.current = () => {
      if (ready.current && !el.error && !el.seeking && !failedOnce) position.current = el.currentTime;
      return report('stop');
    };
    const failed = () => {
      if (cancelled || failedOnce) return;
      failedOnce = true;
      if (!offline && selected?.method === 'DirectPlay' && !fallback) setFallback('stream');
      else if (!offline && selected?.method === 'Transcode' && fallback !== 'compatible') {
        setFallback('compatible');
      } else {
        setError(
          offline
            ? 'This file could not be decoded by the desktop media engine.'
            : 'The video stream could not be played. Try another quality or retry.',
        );
        setLoading(false);
      }
    };
    const update = () => {
      if (!ready.current || failedOnce || el.seeking) return;
      position.current = el.currentTime;
      setMediaTime(el.currentTime);
    };
    const updateDuration = () => {
      if (Number.isFinite(el.duration) && el.duration > 0) setDuration(el.duration);
    };
    const metadata = () => {
      updateDuration();
      if (position.current > 0) {
        el.currentTime = Number.isFinite(el.duration)
          ? Math.min(el.duration, position.current)
          : position.current;
      }
      ready.current = true;
      setLoading(false);
      if (!started) {
        started = true;
        report('start');
      }
      if (wantPlay.current) void el.play().catch(() => setPaused(true));
    };
    const syncTracks = () =>
      setNativeTracks(
        Array.from(el.textTracks).flatMap((track, index) =>
          track.id === 'selected-text'
            ? []
            : [{ index, label: track.label || track.language || `Embedded track ${index + 1}` }],
        ),
      );
    const play = () => {
      wantPlay.current = true;
      setPaused(false);
      report('progress');
    };
    const pause = () => {
      if (cancelled || failedOnce || !ready.current || el.error) return;
      wantPlay.current = false;
      setPaused(true);
      report('progress');
    };
    const seeked = () => {
      update();
      report('progress');
    };
    const flush = () => {
      if (started) report('stop');
    };
    el.addEventListener('loadedmetadata', metadata);
    el.addEventListener('durationchange', updateDuration);
    el.addEventListener('timeupdate', update);
    el.addEventListener('play', play);
    el.addEventListener('pause', pause);
    el.addEventListener('seeked', seeked);
    el.addEventListener('error', failed);
    el.textTracks.addEventListener('addtrack', syncTracks);
    el.textTracks.addEventListener('removetrack', syncTracks);
    window.addEventListener('pagehide', flush);
    const interval = window.setInterval(() => {
      if (started) report('progress');
    }, 10_000);
    const request = offline
      ? call<Stream>('offline_playback', { id: item.Id })
      : call<Stream>('playback', {
          id: item.Id,
          quality: selectedQuality,
          fallback: !!fallback,
          compatibility: fallback === 'compatible',
          audio: audio ?? null,
          subtitle: burn ?? null,
          sourceId: sourceIdRef.current ?? null,
        });
    void request
      .then(async (data) => {
        if (cancelled) return;
        selected = data;
        sourceIdRef.current = data.source ?? undefined;
        setStream(data);
        const hlsStream = data.method === 'Transcode';
        const HlsPlayer = hlsStream ? (await import('hls.js')).default : null;
        if (cancelled) return;
        if (HlsPlayer?.isSupported()) {
          hls = new HlsPlayer({
            enableWorker: false,
            lowLatencyMode: false,
            startPosition: position.current,
          });
          hls.on(HlsPlayer.Events.ERROR, (_, error) => {
            if (error.fatal) failed();
          });
          hls.loadSource(data.url);
          hls.attachMedia(el);
        } else {
          el.src = data.url;
        }
      })
      .catch((e) => {
        if (!cancelled) {
          setError(message(e));
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
      clearInterval(interval);
      if (started) report('stop');
      el.removeEventListener('loadedmetadata', metadata);
      el.removeEventListener('durationchange', updateDuration);
      el.removeEventListener('timeupdate', update);
      el.removeEventListener('play', play);
      el.removeEventListener('pause', pause);
      el.removeEventListener('seeked', seeked);
      el.removeEventListener('error', failed);
      el.textTracks.removeEventListener('addtrack', syncTracks);
      el.textTracks.removeEventListener('removetrack', syncTracks);
      window.removeEventListener('pagehide', flush);
      hls?.destroy();
      el.pause();
      el.removeAttribute('src');
      el.load();
    };
  }, [item.Id, offline, selectedQuality, fallback, retry, audio, burn]);

  useEffect(() => {
    sourceIdRef.current = undefined;
  }, [item.Id]);

  useEffect(() => {
    if (video.current) video.current.playbackRate = speed;
  }, [speed, stream]);

  // Fetch and parse server WebVTT subtitles directly (avoids WebKitGTK <track>/TextTrack.id bugs).
  const activeVttUrl = stream?.tracks.find(
    (t) => t.kind === 'subtitle' && t.index === subtitle && t.url,
  )?.url;
  useEffect(() => {
    if (!activeVttUrl) {
      setVttCues([]);
      return;
    }
    const ac = new AbortController();
    void fetch(activeVttUrl, { signal: ac.signal })
      .then((res) => (res.ok ? res.text() : ''))
      .then((body) => {
        if (!ac.signal.aborted) setVttCues(body ? parseVtt(body) : []);
      })
      .catch(() => {
        if (!ac.signal.aborted) setVttCues([]);
      });
    return () => ac.abort();
  }, [activeVttUrl]);

  useEffect(() => {
    if (!activeVttUrl) return;
    const el = video.current;
    if (!el) return;
    const updateVtt = () => {
      const t = el.currentTime;
      const active = vttCues
        .filter((cue) => cue.start + subtitleOffset <= t && t <= cue.end + subtitleOffset)
        .map((cue) => cue.text)
        .join('\n');
      setText(active);
    };
    el.addEventListener('timeupdate', updateVtt);
    el.addEventListener('seeked', updateVtt);
    updateVtt();
    return () => {
      el.removeEventListener('timeupdate', updateVtt);
      el.removeEventListener('seeked', updateVtt);
      setText('');
    };
  }, [activeVttUrl, vttCues, subtitleOffset]);

  // Native embedded textTracks fallback (offline files).
  useEffect(() => {
    const el = video.current!;
    if (activeVttUrl) {
      for (const t of Array.from(el.textTracks)) t.mode = 'disabled';
      return;
    }
    const track = nativeSelected != null ? el.textTracks[nativeSelected] : undefined;
    for (const t of Array.from(el.textTracks)) t.mode = t === track ? 'hidden' : 'disabled';
    if (!track) {
      setText('');
      return;
    }
    const update = () => {
      applyCueOffset(track, subtitleOffset);
      setText(
        Array.from(track.activeCues ?? [])
          .map((cue) => ('text' in cue ? String(cue.text).replace(/<[^>]*>/g, '') : ''))
          .join('\n'),
      );
    };
    track.addEventListener('cuechange', update);
    update();
    return () => {
      setText('');
      track.removeEventListener('cuechange', update);
    };
  }, [stream, activeVttUrl, nativeSelected, nativeTracks.length, subtitleOffset]);

  function nudgeSubtitleOffset(delta: number) {
    setSubtitleOffset((prev) => {
      const nextOffset = Math.max(-5, Math.min(5, Math.round((prev + delta) * 100) / 100));
      clearTimeout(syncBadgeTimer.current);
      setSyncBadge(
        `Subtitles ${nextOffset >= 0 ? '+' : ''}${nextOffset.toFixed(2)}s`,
      );
      syncBadgeTimer.current = window.setTimeout(() => setSyncBadge(''), 2000);
      return nextOffset;
    });
  }

  useEffect(() => () => clearTimeout(syncBadgeTimer.current), []);

  const playerRemoteRef = useRef({
    shown: false,
    options: undefined as 'Quality' | 'Audio' | 'Subtitles' | 'Speed' | undefined,
    toggle: () => {},
    seek: (_s: number) => {},
    wake: () => {},
    exit: () => {},
    closeOptions: () => {},
  });

  useEffect(() => {
    let live = true;
    let unPlaystate: (() => void) | undefined;
    let unCommand: (() => void) | undefined;

    void listen<IncomingPlaystate>('connect:playstate', (event) => {
      if (!live) return;
      const el = video.current;
      if (!el) return;
      wake();
      switch (event.payload.command) {
        case 'PlayPause':
          if (el.paused) void el.play().catch(() => {});
          else el.pause();
          break;
        case 'Pause':
          el.pause();
          break;
        case 'Unpause':
          void el.play().catch(() => {});
          break;
        case 'Stop':
          void exitPlayer();
          break;
        case 'Seek':
          if (event.payload.seek_position_ticks != null) {
            seek(seconds(event.payload.seek_position_ticks));
          }
          break;
        case 'NextTrack':
          if (playing.next) next(playing.next);
          break;
      }
    }).then((unsub) => {
      if (live) unPlaystate = unsub;
      else unsub();
    });

    void listen<IncomingCommand>('connect:command', (event) => {
      if (!live) return;
      const el = video.current;
      if (!el) return;
      const args = event.payload.arguments ?? {};
      const state = playerRemoteRef.current;
      switch (event.payload.name) {
        case 'MoveUp':
        case 'MoveDown':
        case 'MoveLeft':
        case 'MoveRight': {
          const keyMap = {
            MoveUp: 'ArrowUp',
            MoveDown: 'ArrowDown',
            MoveLeft: 'ArrowLeft',
            MoveRight: 'ArrowRight',
          } as const;
          if (!state.shown && !state.options) {
            if (event.payload.name === 'MoveLeft') {
              state.seek(position.current - 10);
              state.wake();
            } else if (event.payload.name === 'MoveRight') {
              state.seek(position.current + 30);
              state.wake();
            } else {
              state.wake();
              requestAnimationFrame(() => focusTarget('player-toggle'));
            }
          } else {
            state.wake();
            moveFocus(keyMap[event.payload.name]);
          }
          break;
        }
        case 'Select':
          if (!state.shown && !state.options) {
            state.toggle();
            state.wake();
          } else {
            state.wake();
            activateFocused();
          }
          break;
        case 'Back':
          if (state.options) {
            state.closeOptions();
          } else {
            state.exit();
          }
          break;
        case 'SetVolume': {
          const raw = Number(args.Volume);
          if (Number.isFinite(raw)) {
            const level = Math.max(0, Math.min(1, raw / 100));
            setVolume(level);
            setMuted(level === 0);
            el.volume = level;
            el.muted = level === 0;
            state.wake();
          }
          break;
        }
        case 'VolumeUp': {
          const nextVol = Math.min(1, Number(((el.muted ? 0 : el.volume) + 0.1).toFixed(2)));
          setVolume(nextVol);
          setMuted(false);
          el.volume = nextVol;
          el.muted = false;
          state.wake();
          break;
        }
        case 'VolumeDown': {
          const nextVol = Math.max(0, Number(((el.muted ? 0 : el.volume) - 0.1).toFixed(2)));
          setVolume(nextVol);
          setMuted(nextVol === 0);
          el.volume = nextVol;
          el.muted = nextVol === 0;
          state.wake();
          break;
        }
        case 'ToggleMute': {
          const nextMuted = !el.muted;
          setMuted(nextMuted);
          el.muted = nextMuted;
          state.wake();
          break;
        }
        case 'SetAudioStreamIndex': {
          const idx = Number(args.Index);
          if (Number.isFinite(idx)) setAudio(idx < 0 ? undefined : idx);
          break;
        }
        case 'SetSubtitleStreamIndex': {
          const idx = Number(args.Index);
          if (Number.isFinite(idx)) {
            if (idx < 0) selectSubtitle();
            else {
              const target = stream?.tracks.find((t) => t.kind === 'subtitle' && t.index === idx);
              selectSubtitle(idx, !target?.url);
            }
          }
          break;
        }
      }
    }).then((unsub) => {
      if (live) unCommand = unsub;
      else unsub();
    });

    return () => {
      live = false;
      unPlaystate?.();
      unCommand?.();
    };
  }, [playing.next, stream]);

  useEffect(() => {
    focusTarget('player-toggle');
    const timer = window.setInterval(() => {
      if (Date.now() - lastInput.current > 4600) setControls(false);
    }, 500);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    if (!options) return;
    requestAnimationFrame(() => focusTarget('option-close'));
  }, [options]);

  function seek(value: number) {
    const el = video.current;
    if (!el || !Number.isFinite(value)) return;
    const limit = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : duration;
    if (!(limit > 0)) return;
    const target = Math.min(limit, Math.max(0, value));
    position.current = target;
    if (ready.current) el.currentTime = target;
    setMediaTime(target);
  }
  async function exitPlayer() {
    if (exiting.current) return;
    exiting.current = true;
    video.current?.pause();
    await saveOnExit.current();
    close();
  }
  function toggle() {
    const el = video.current;
    if (!el) return;
    if (el.paused) void el.play().catch(() => {});
    else el.pause();
  }
  function wake() {
    lastInput.current = Date.now();
    setControls(true);
  }
  function choose(option: Option) {
    optionButton.current = 'player-' + option.toLowerCase();
    setOptions(option);
  }
  function dismiss() {
    setOptions(undefined);
    wake();
    requestAnimationFrame(() => focusTarget(optionButton.current));
  }
  function selectSubtitle(index?: number, bitmap = false) {
    setNativeSelected(undefined);
    setSubtitle(bitmap ? undefined : index);
    setBurn(bitmap ? index : undefined);
  }
  const segment = stream?.segments.find(
    (s) =>
      ['Intro', 'Outro', 'Preview', 'Recap'].includes(s.Type) &&
      mediaTime >= seconds(s.StartTicks) &&
      mediaTime < seconds(s.EndTicks),
  );
  useEffect(() => {
    if (preferences.skip_intro && segment?.Type === 'Intro') seek(seconds(segment.EndTicks));
  }, [segment, preferences.skip_intro]);

  const remainingSeconds = duration > 0 ? Math.max(0, Math.ceil(duration - mediaTime)) : 0;
  const showUpNext =
    !!playing.next &&
    !upNextDismissed &&
    !options &&
    !error &&
    !loading &&
    (segment?.Type === 'Outro' || (duration > 40 && mediaTime > 5 && remainingSeconds <= 25));

  const shown = controls || scrubbing || paused || loading || !!options || !!error || !!segment;
  playerRemoteRef.current = {
    shown,
    options,
    toggle,
    seek,
    wake,
    exit: () => void exitPlayer(),
    closeOptions: () => setOptions(undefined),
  };
  useEffect(() => {
    if (!shown) player.current?.focus({ preventScroll: true });
  }, [shown]);
  const serverAudio = stream?.tracks.filter((t) => t.kind === 'audio') ?? [];
  const serverSubtitles = stream?.tracks.filter((t) => t.kind === 'subtitle') ?? [];
  const hasSubtitles = serverSubtitles.length > 0 || nativeTracks.length > 0;

  useGamepadAction((event) => {
    wake();
    if (event.action === 'confirm' && !shown) {
      toggle();
      return true;
    }
    if (options) {
      if (
        event.action === 'prev_tab' ||
        event.action === 'next_tab' ||
        event.action === 'page_up' ||
        event.action === 'page_down' ||
        event.action === 'secondary' ||
        event.action === 'tertiary' ||
        event.action === 'menu'
      ) {
        return true;
      }
      return false;
    }
    switch (event.action) {
      case 'prev_tab':
        seek(position.current - 10);
        return true;
      case 'next_tab':
        seek(position.current + 30);
        return true;
      case 'page_up':
        seek(position.current - 30);
        return true;
      case 'page_down':
        seek(position.current + 60);
        return true;
      case 'secondary':
        if (hasSubtitles) choose('Subtitles');
        else if (!offline) choose('Quality');
        return true;
      case 'tertiary':
        if (segment) seek(seconds(segment.EndTicks));
        else if (!offline) choose('Quality');
        return true;
      case 'menu':
        toggle();
        return true;
      case 'fullscreen':
        fullscreen();
        return true;
      default:
        return false;
    }
  });

  const playerHints: ControlHint[] = options
    ? [
        { glyph: 'confirm', label: 'Choose' },
        { glyph: 'back', label: 'Done' },
      ]
    : [
        { glyph: 'confirm', label: paused ? 'Play' : 'Pause' },
        { glyph: 'bumpers', label: 'Seek' },
        ...(segment
          ? [{ glyph: 'tertiary' as const, label: `Skip ${segment.Type.toLowerCase()}` }]
          : hasSubtitles
            ? [{ glyph: 'secondary' as const, label: 'Subtitles' }]
            : !offline
              ? [{ glyph: 'tertiary' as const, label: 'Quality' }]
              : []),
        { glyph: 'back', label: 'Exit' },
      ];
  return (
    <section
      className="player"
      ref={player}
      tabIndex={-1}
      data-focus-scope="active"
      data-idle={!shown || undefined}
      onMouseMove={wake}
      onKeyDown={(e) => {
        wake();
        if (isBackKey(e.key) || (e.key === 'Backspace' && e.target instanceof HTMLButtonElement)) {
          e.preventDefault();
          e.stopPropagation();
          if (options) dismiss();
          else void exitPlayer();
        } else if (!options && (e.key === 'ArrowLeft' || e.key === 'ArrowRight')) {
          e.preventDefault();
          e.stopPropagation();
          seek(position.current + (e.key === 'ArrowRight' ? 10 : -10));
        } else if (!shown && e.key.startsWith('Arrow')) {
          e.preventDefault();
          requestAnimationFrame(() => focusTarget('player-toggle'));
        } else if ([' ', 'k', 'mediaplaypause'].includes(e.key.toLowerCase())) {
          e.preventDefault();
          e.stopPropagation();
          if (!e.repeat) toggle();
        } else if (e.key === 'MediaStop') {
          e.preventDefault();
          void exitPlayer();
        } else if (e.key === 'MediaTrackNext' && playing.next) {
          e.preventDefault();
          next(playing.next);
        } else if (!options && (e.key === '[' || e.key === ']')) {
          e.preventDefault();
          nudgeSubtitleOffset(e.key === ']' ? 0.25 : -0.25);
        }
      }}
    >
      <video
        ref={video}
        crossOrigin="anonymous"
        preload="auto"
        playsInline
        onClick={toggle}
        onEnded={() => {
          if (playing.next) next(playing.next);
          else close();
        }}
      />
      {text && (
        <div className={'video-caption' + (shown ? ' controls-shown' : '')}>
          <span style={captionCss(preferences.subtitles)}>{text}</span>
        </div>
      )}
      {shown && (
        <>
          <div className="player-top">
            <button className="icon-button" aria-label="Back to browsing" onClick={() => void exitPlayer()}>
              <ArrowLeft />
            </button>
            <div className="player-heading">
              <FittedTitle text={item.Name} as="strong" lines={1} />
              <small>{episode(item)}</small>
            </div>
            <div className="player-top-actions tail" data-focus-row>
              {!offline && onOpenConnect && (
                <button
                  className="icon-button connect-trigger"
                  aria-label="Send to another device"
                  title="Findroid Connect"
                  onClick={() =>
                    onOpenConnect({
                      item,
                      position: position.current,
                      audio,
                      subtitle: subtitle ?? burn,
                    })
                  }
                >
                  <Cast />
                  {hasConnectDevices && <span className="connect-dot" aria-hidden="true" />}
                </button>
              )}
              <button className="icon-button" aria-label="Toggle fullscreen" onClick={fullscreen}>
                <Maximize />
              </button>
            </div>
          </div>
          {syncBadge && (
            <div className="subtitle-sync-toast" role="status">
              {syncBadge}
            </div>
          )}
          <div className="player-center">
            {loading && !error && <p className="player-status">Opening video…</p>}
            {error && (
              <StateMessage
                title="Playback interrupted"
                body={error}
                action={
                  <button className="pill primary" onClick={() => setRetry(retry + 1)}>
                    Retry
                  </button>
                }
              />
            )}
          </div>
          <div className="player-bottom">
            {(((segment && !(showUpNext && segment.Type === 'Outro')) && !options) || (gamepadBar?.show && !options)) && (
              <div className="player-bottom-meta">
                {segment && !(showUpNext && segment.Type === 'Outro') && !options ? (
                  <button className="pill secondary segment" onClick={() => seek(seconds(segment.EndTicks))}>
                    Skip {segment.Type.toLowerCase()}
                    <SkipForward />
                  </button>
                ) : (
                  <span />
                )}
                {gamepadBar?.show && !options && (
                  <GamepadBar inline hints={playerHints} style={gamepadBar.style} />
                )}
              </div>
            )}
            <Timeline
              position={mediaTime}
              duration={duration}
              seek={seek}
              chapters={stream?.chapters}
              trickplay={stream?.trickplay}
              onScrubbingChange={(active) => {
                setScrubbing(active);
                wake();
              }}
            />
            <div className="transport" data-focus-row>
              <button
                className="icon-button"
                aria-label="Rewind 10 seconds"
                onClick={() => seek(mediaTime - 10)}
              >
                <Rewind />
              </button>
              <button
                className="icon-button primary"
                data-focus-id="player-toggle"
                data-initial
                aria-label={paused ? 'Play' : 'Pause'}
                onClick={toggle}
              >
                {paused ? <Play fill="currentColor" /> : <Pause fill="currentColor" />}
              </button>
              <button
                className="icon-button"
                aria-label="Forward 30 seconds"
                onClick={() => seek(mediaTime + 30)}
              >
                <FastForward />
              </button>
              {playing.next && (
                <button
                  className="icon-button"
                  aria-label="Next episode"
                  onClick={() => next(playing.next!)}
                >
                  <SkipForward />
                </button>
              )}
              <button
                className="icon-button"
                aria-label={muted ? 'Unmute' : 'Mute'}
                onClick={() => {
                  setMuted(!muted);
                  video.current!.muted = !muted;
                }}
              >
                {muted ? <VolumeX /> : <Volume2 />}
              </button>
              <input
                className="player-volume"
                aria-label="Volume"
                type="range"
                min={0}
                max={1}
                step={0.01}
                value={muted ? 0 : volume}
                onChange={(event) => {
                  const level = Number(event.target.value);
                  setVolume(level);
                  setMuted(level === 0);
                  if (video.current) {
                    video.current.volume = level;
                    video.current.muted = level === 0;
                  }
                }}
                onKeyDown={(event) => {
                  if (['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(event.key)) {
                    event.stopPropagation();
                  }
                }}
              />
              <span className="tail" />
              {!offline && (
                <button className="quiet" data-focus-id="player-quality" onClick={() => choose('Quality')}>
                  <Settings2 />
                  {qualityLabel(selectedQuality)}
                </button>
              )}
              {serverAudio.length > 0 && (
                <button className="quiet" data-focus-id="player-audio" onClick={() => choose('Audio')}>
                  Audio
                </button>
              )}
              {(serverSubtitles.length > 0 || nativeTracks.length > 0) && (
                <button
                  className="quiet"
                  data-focus-id="player-subtitles"
                  onClick={() => choose('Subtitles')}
                >
                  <Captions />
                  Subtitles
                </button>
              )}
              <button className="quiet" data-focus-id="player-speed" onClick={() => choose('Speed')}>
                {speed}×
              </button>
            </div>
          </div>
        </>
      )}
      {showUpNext && playing.next && (
        <aside className={'up-next-card' + (shown ? ' controls-shown' : '')} aria-label="Up next">
          <div className="up-next-thumb">
            <Artwork src={playing.next.Frame || playing.next.Backdrop || playing.next.Poster} />
          </div>
          <div className="up-next-copy">
            <span className="up-next-eyebrow">
              Up next{remainingSeconds > 0 ? ` · ${remainingSeconds}s` : ''}
            </span>
            <strong>{playing.next.Name}</strong>
            {episode(playing.next) && <small>{episode(playing.next)}</small>}
            <div className="up-next-actions" data-focus-row>
              <button className="pill primary" onClick={() => next(playing.next!)}>
                <Play fill="currentColor" />
                Play now
              </button>
              <button
                className="icon-button"
                aria-label="Hide up next"
                onClick={() => setUpNextDismissed(true)}
              >
                <X />
              </button>
            </div>
          </div>
        </aside>
      )}
      {options && (
        <div className="option-scrim" data-focus-scope="active">
          <section className="option-panel" aria-label={options}>
            <header>
              <h2>{options}</h2>
              <button className="quiet" data-focus-id="option-close" onClick={dismiss}>
                Done
              </button>
            </header>
            {options === 'Quality' && (
              <ChoiceList
                values={qualityOptions.map(qualityLabel)}
                active={qualityLabel(selectedQuality)}
                onChange={(label) => {
                  const q = qualityOptions.find((q) => qualityLabel(q) === label) ?? 0;
                  setFallback(undefined);
                  setQuality(q);
                  dismiss();
                }}
              />
            )}
            {options === 'Speed' && (
              <ChoiceList
                values={['0.75', '1', '1.25', '1.5', '2']}
                active={String(speed)}
                onChange={(value) => {
                  setSpeed(+value);
                  dismiss();
                }}
              />
            )}
            {options === 'Audio' && (
              <div className="option-items">
                <button
                  className="choice"
                  aria-pressed={audio == null}
                  onClick={() => {
                    setAudio(undefined);
                    dismiss();
                  }}
                >
                  Default
                </button>
                {serverAudio.map((t) => (
                  <button
                    className="choice"
                    key={t.index}
                    aria-pressed={audio === t.index}
                    onClick={() => {
                      setAudio(t.index);
                      dismiss();
                    }}
                  >
                    {t.label}
                  </button>
                ))}
              </div>
            )}
            {options === 'Subtitles' && (
              <div className="option-items">
                <div className="subtitle-sync-row">
                  <div>
                    <strong>Timing offset</strong>
                    <small>Nudge with [ and ] during playback</small>
                  </div>
                  <div className="subtitle-sync-controls" data-focus-row>
                    <button
                      className="icon-button"
                      aria-label="Earlier by 0.25 seconds"
                      onClick={() => nudgeSubtitleOffset(-0.25)}
                    >
                      <Minus />
                    </button>
                    <span className="subtitle-sync-value">
                      {subtitleOffset >= 0 ? '+' : ''}
                      {subtitleOffset.toFixed(2)}s
                    </span>
                    <button
                      className="icon-button"
                      aria-label="Later by 0.25 seconds"
                      onClick={() => nudgeSubtitleOffset(0.25)}
                    >
                      <Plus />
                    </button>
                    {subtitleOffset !== 0 && (
                      <button
                        className="icon-button"
                        aria-label="Reset subtitle offset"
                        onClick={() => setSubtitleOffset(0)}
                      >
                        <RotateCcw />
                      </button>
                    )}
                  </div>
                </div>
                <button
                  className="choice"
                  aria-pressed={subtitle == null && burn == null && nativeSelected == null}
                  onClick={() => {
                    selectSubtitle();
                    dismiss();
                  }}
                >
                  Off
                </button>
                {serverSubtitles.map((t) => (
                  <button
                    className="choice"
                    key={t.index}
                    aria-pressed={subtitle === t.index || burn === t.index}
                    onClick={() => {
                      selectSubtitle(t.index, !t.url);
                      dismiss();
                    }}
                  >
                    {t.label}
                  </button>
                ))}
                {!serverSubtitles.length &&
                  nativeTracks.map((t) => (
                    <button
                      className="choice"
                      key={t.index}
                      aria-pressed={nativeSelected === t.index}
                      onClick={() => {
                        setNativeSelected(t.index);
                        dismiss();
                      }}
                    >
                      {t.label}
                    </button>
                  ))}
              </div>
            )}
          </section>
          {gamepadBar?.show && (
            <GamepadBar hints={playerHints} style={gamepadBar.style} />
          )}
        </div>
      )}
    </section>
  );
}
