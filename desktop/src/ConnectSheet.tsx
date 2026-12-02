import { useCallback, useEffect, useState } from 'react';
import {
  ArrowDownToLine,
  Cast,
  FastForward,
  Monitor,
  Pause,
  Play,
  RefreshCw,
  Rewind,
  Send,
  Smartphone,
  Square,
  Volume2,
  VolumeX,
} from 'lucide-react';
import { Artwork } from './Theater';
import { focusTarget, isBackKey } from './focus';
import { call, episode, message, seconds, time, type Item, type RemoteSession } from './model';

export interface LocalPlaybackSnapshot {
  item: Item;
  position: number;
  audio?: number;
  subtitle?: number;
}

function isPhoneDevice(session: RemoteSession): boolean {
  const text = `${session.device_name} ${session.client}`.toLowerCase();
  return ['android', 'phone', 'pixel', 'galaxy', 'oneplus', 'iphone', 'mobile', 'redmi', 'nothing'].some(
    (k) => text.includes(k),
  );
}

export function ConnectSheet({
  currentPlayback,
  onClose,
  onSent,
  onPull,
  notify,
}: {
  currentPlayback?: LocalPlaybackSnapshot;
  onClose: () => void;
  onSent: (deviceName: string) => void;
  onPull: (item: Item, positionSeconds: number) => void;
  notify: (text: string) => void;
}) {
  const [devices, setDevices] = useState<RemoteSession[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string>();
  const [error, setError] = useState('');
  const [textDrafts, setTextDrafts] = useState<Record<string, string>>({});

  const refresh = useCallback(async (quiet = false) => {
    if (!quiet) setLoading(true);
    try {
      const list = await call<RemoteSession[]>('connect_devices');
      setDevices(list);
      setError('');
    } catch (e) {
      setError(message(e));
    } finally {
      if (!quiet) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh(false);
    requestAnimationFrame(() => focusTarget('connect-close'));
    const timer = window.setInterval(() => void refresh(true), 4000);
    return () => clearInterval(timer);
  }, [refresh]);

  async function sendHere(session: RemoteSession) {
    if (!currentPlayback) return;
    setBusyId(session.id);
    try {
      await call('connect_handoff', {
        sessionId: session.id,
        itemId: currentPlayback.item.Id,
        positionSeconds: currentPlayback.position,
        audioStreamIndex: currentPlayback.audio ?? null,
        subtitleStreamIndex: currentPlayback.subtitle ?? null,
      });
      onSent(session.device_name);
    } catch (e) {
      notify(message(e));
    } finally {
      setBusyId(undefined);
    }
  }

  async function pullHere(session: RemoteSession) {
    if (!session.now_playing) return;
    const position = seconds(session.position_ticks ?? 0);
    setBusyId(session.id);
    try {
      if (session.supports_remote) {
        await call('connect_playstate', {
          sessionId: session.id,
          command: 'Stop',
          seekSeconds: null,
        }).catch(() => {});
      }
      onPull(session.now_playing, position);
    } finally {
      setBusyId(undefined);
    }
  }

  async function remotePlaystate(session: RemoteSession, command: string, seekSeconds?: number) {
    setBusyId(session.id);
    try {
      await call('connect_playstate', {
        sessionId: session.id,
        command,
        seekSeconds: seekSeconds ?? null,
      });
      window.setTimeout(() => void refresh(true), 350);
    } catch (e) {
      notify(message(e));
    } finally {
      setBusyId(undefined);
    }
  }

  async function remoteCommand(
    session: RemoteSession,
    name: string,
    args?: Record<string, unknown>,
  ) {
    try {
      await call('connect_command', {
        sessionId: session.id,
        name,
        arguments: args ?? {},
      });
      window.setTimeout(() => void refresh(true), 350);
    } catch (e) {
      notify(message(e));
    }
  }

  return (
    <div
      className="option-scrim connect-scrim"
      data-focus-scope="active"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
      onKeyDown={(e) => {
        if (isBackKey(e.key)) {
          e.preventDefault();
          e.stopPropagation();
          onClose();
        }
      }}
    >
      <section className="option-panel connect-panel" aria-label="Findroid Connect">
        <header className="connect-header">
          <div className="connect-title">
            <Cast aria-hidden="true" />
            <div>
              <h2>Findroid Connect</h2>
              <p className="connect-sub">
                {currentPlayback
                  ? `Send “${currentPlayback.item.Name}” or control another device`
                  : 'Hand off playback or control active devices on your Jellyfin account'}
              </p>
            </div>
          </div>
          <div className="connect-header-actions" data-focus-row>
            <button
              className="icon-button"
              aria-label="Refresh devices"
              onClick={() => void refresh(false)}
            >
              <RefreshCw />
            </button>
            <button className="quiet" data-focus-id="connect-close" onClick={onClose}>
              Done
            </button>
          </div>
        </header>

        {loading && !devices.length && <p className="connect-empty">Looking for Findroid devices…</p>}
        {error && <p className="connect-empty error">{error}</p>}
        {!loading && !error && !devices.length && (
          <div className="connect-empty-card">
            <Cast aria-hidden="true" />
            <strong>No other active devices found</strong>
            <p>
              Open Findroid on your Android phone or another device signed into the same Jellyfin
              account to hand off playback or control it remotely.
            </p>
          </div>
        )}

        <div className="connect-list">
          {devices.map((session) => {
            const playingItem = session.now_playing;
            const posSec = seconds(session.position_ticks ?? 0);
            const durSec = seconds(playingItem?.RunTimeTicks);
            const pct = durSec > 0 ? Math.min(100, (posSec / durSec) * 100) : 0;
            const busy = busyId === session.id;
            const draft = textDrafts[session.id] ?? '';
            return (
              <article className="connect-device" key={session.id}>
                <div className="connect-device-head">
                  <div className="connect-device-info">
                    <span className="connect-device-icon" aria-hidden="true">
                      {isPhoneDevice(session) ? <Smartphone /> : <Monitor />}
                    </span>
                    <div>
                      <strong>{session.device_name}</strong>
                      <small>
                        {session.client}
                        {session.user_name ? ` · ${session.user_name}` : ''}
                      </small>
                    </div>
                  </div>
                  <div className="connect-device-badges">
                    <span
                      className={
                        'connect-status' +
                        (playingItem
                          ? session.is_paused
                            ? ' is-paused'
                            : ' is-playing'
                          : '')
                      }
                    >
                      <span className="connect-status-dot" aria-hidden="true" />
                      {playingItem ? (session.is_paused ? 'Paused' : 'Playing') : 'Ready'}
                    </span>
                    {currentPlayback && session.supports_remote && (
                      <button
                        className="pill primary connect-cta"
                        disabled={busy}
                        onClick={() => void sendHere(session)}
                      >
                        <Send />
                        Send here
                      </button>
                    )}
                  </div>
                </div>

                {playingItem && (
                  <div className="connect-now">
                    <div className="connect-now-media">
                      <div className="connect-now-thumb">
                        <Artwork src={playingItem.Frame || playingItem.Backdrop || playingItem.Poster} />
                      </div>
                      <div className="connect-now-copy">
                        <strong>{playingItem.Name}</strong>
                        {episode(playingItem) && <small>{episode(playingItem)}</small>}
                        <div className="connect-now-progress">
                          <div className="connect-now-bar">
                            <i style={{ width: `${pct}%` }} />
                          </div>
                          <span>
                            {time(posSec)}
                            {durSec > 0 ? ` / ${time(durSec)}` : ''}
                          </span>
                        </div>
                      </div>
                      <button
                        className="pill secondary connect-cta"
                        disabled={busy}
                        onClick={() => void pullHere(session)}
                      >
                        <ArrowDownToLine />
                        Pull here
                      </button>
                    </div>

                    {session.supports_remote && (
                      <div className="connect-controls" data-focus-row>
                        <button
                          className="icon-button"
                          aria-label="Rewind 10 seconds"
                          disabled={busy}
                          onClick={() => void remotePlaystate(session, 'Seek', Math.max(0, posSec - 10))}
                        >
                          <Rewind />
                        </button>
                        <button
                          className="icon-button primary"
                          aria-label={session.is_paused ? 'Resume' : 'Pause'}
                          disabled={busy}
                          onClick={() => void remotePlaystate(session, 'PlayPause')}
                        >
                          {session.is_paused ? (
                            <Play fill="currentColor" />
                          ) : (
                            <Pause fill="currentColor" />
                          )}
                        </button>
                        <button
                          className="icon-button"
                          aria-label="Forward 30 seconds"
                          disabled={busy}
                          onClick={() =>
                            void remotePlaystate(
                              session,
                              'Seek',
                              durSec > 0 ? Math.min(durSec, posSec + 30) : posSec + 30,
                            )
                          }
                        >
                          <FastForward />
                        </button>
                        <button
                          className="icon-button"
                          aria-label="Stop remote playback"
                          disabled={busy}
                          onClick={() => void remotePlaystate(session, 'Stop')}
                        >
                          <Square />
                        </button>
                        <button
                          className="icon-button"
                          aria-label={session.is_muted ? 'Unmute' : 'Mute'}
                          onClick={() => void remoteCommand(session, 'ToggleMute')}
                        >
                          {session.is_muted ? <VolumeX /> : <Volume2 />}
                        </button>
                        <input
                          className="connect-volume"
                          type="range"
                          min={0}
                          max={100}
                          step={5}
                          aria-label={`Volume for ${session.device_name}`}
                          value={session.is_muted ? 0 : (session.volume ?? 100)}
                          onChange={(e) =>
                            void remoteCommand(session, 'SetVolume', { Volume: String(e.target.value) })
                          }
                        />
                      </div>
                    )}
                  </div>
                )}

                {session.supports_remote && (
                  <form
                    className="connect-send-text"
                    onSubmit={(e) => {
                      e.preventDefault();
                      const value = draft.trim();
                      if (!value) return;
                      void remoteCommand(session, 'SendString', { String: value });
                      setTextDrafts((prev) => ({ ...prev, [session.id]: '' }));
                      notify(`Sent search text to ${session.device_name}.`);
                    }}
                  >
                    <input
                      type="text"
                      placeholder={`Send search text to ${session.device_name}…`}
                      value={draft}
                      onChange={(e) =>
                        setTextDrafts((prev) => ({ ...prev, [session.id]: e.target.value }))
                      }
                    />
                    <button className="quiet" type="submit" disabled={!draft.trim()}>
                      <Send />
                      Send
                    </button>
                  </form>
                )}
              </article>
            );
          })}
        </div>
      </section>
    </div>
  );
}
