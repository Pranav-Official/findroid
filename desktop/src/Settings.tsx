import { useEffect, useState } from 'react';
import { Check, Copy, Gamepad2, Monitor, QrCode, RefreshCw, RotateCcw, ShieldCheck, Smartphone, Trash2, Tv } from 'lucide-react';
import { AddAccount, ChoiceList, RowOrder } from './Theater';
import { GamepadBar, GamepadGlyph, type ControlHint } from './GamepadBar';
import { useGamepadAction } from './gamepad';
import {
  call,
  clampUiScale,
  colorThemes,
  defaultColorTheme,
  defaultUiScale,
  message,
  qualityLabel,
  qualityOptions,
  resolveColorTheme,
  subtitlePresets,
  uiScaleLevels,
  uiScaleOption,
  type ColorThemeId,
  type ControllerPromptPreference,
  type ControllerStyle,
  type GamepadStatus,
  type PairingQr,
  type Preferences,
  type Profile,
  type Session,
  type SubtitleStyle,
} from './model';

const settingsTabs = ['Accounts', 'Interface', 'Controller', 'Home', 'Playback', 'Subtitles'] as const;
const promptModes: { value: ControllerPromptPreference; label: string }[] = [
  { value: 'auto', label: 'Auto' },
  { value: 'xbox', label: 'Xbox' },
  { value: 'playstation', label: 'PlayStation' },
];
const controllerGuide: { glyph: ControlHint['glyph']; action: string; detail: string }[] = [
  { glyph: 'dpad', action: 'Navigate', detail: 'Move focus with D-Pad or left stick' },
  { glyph: 'confirm', action: 'Select', detail: 'Open title, toggle switch, or play / pause' },
  { glyph: 'back', action: 'Back / Exit', detail: 'Go back a screen or close the player' },
  { glyph: 'bumpers', action: 'Switch tabs / Seek', detail: 'Cycle views & settings, or seek −10s / +30s' },
  { glyph: 'secondary', action: 'Search / Subtitles', detail: 'Open search while browsing, subtitles in player' },
  { glyph: 'tertiary', action: 'Fullscreen / Quality', detail: 'Toggle fullscreen, or skip intro / quality in player' },
  { glyph: 'triggers', action: 'Scroll / Big seek', detail: 'Page scroll while browsing, −30s / +60s in player' },
  { glyph: 'menu', action: 'Settings / Play', detail: 'Open Settings while browsing, play / pause in player' },
];

const rgba = (hex: string, opacity: number) =>
  /^#[0-9a-f]{6}$/i.test(hex)
    ? `rgba(${[1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)).join(',')},${opacity / 100})`
    : 'white';
export function captionCss(s: SubtitleStyle) {
  return {
    color: rgba(s.color, s.opacity),
    backgroundColor: rgba(s.background, s.background_opacity),
    fontFamily: s.font,
    fontSize: `${s.size / 100}em`,
    textShadow: s.width
      ? Array.from({ length: 8 }, (_, i) => {
          const angle = (Math.PI * i) / 4;
          return `${Math.cos(angle) * s.width}px ${Math.sin(angle) * s.width}px 0 ${s.stroke}`;
        }).join(',')
      : 'none',
  };
}
export function Settings({
  profile,
  profiles,
  preferences,
  gamepadStatus,
  controllerStyle,
  onPreferences,
  onSession,
  add,
  notify,
}: {
  profile: Profile;
  profiles: Profile[];
  preferences: Preferences;
  gamepadStatus: GamepadStatus;
  controllerStyle: ControllerStyle;
  onPreferences: (p: Preferences) => void;
  onSession: (s: Session) => void;
  add: () => void;
  notify: (text: string) => void;
}) {
  const [tab, setTab] = useState<(typeof settingsTabs)[number]>('Accounts');
  const [remove, setRemove] = useState<Profile | null>(null);
  const [scanning, setScanning] = useState(false);
  const [pairing, setPairing] = useState<PairingQr | null>(null);
  const [pairingBusy, setPairingBusy] = useState(false);
  const [pairSeconds, setPairSeconds] = useState(0);
  const [pairCopied, setPairCopied] = useState(false);

  useEffect(() => {
    if (!pairing) return;
    setPairSeconds(120);
    setPairCopied(false);
    const interval = window.setInterval(() => {
      setPairSeconds((prev) => {
        if (prev <= 1) {
          setPairing(null);
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        setPairing(null);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => {
      window.clearInterval(interval);
      window.removeEventListener('keydown', onKey);
    };
  }, [pairing]);

  async function openPairingQr(hostOverride?: string) {
    setPairingBusy(true);
    try {
      const qr = await call<PairingQr>('create_pairing_qr', {
        hostOverride: hostOverride ?? null,
      });
      setPairing(qr);
    } catch (e) {
      notify(message(e));
    } finally {
      setPairingBusy(false);
    }
  }

  useGamepadAction((event) => {
    if (event.action !== 'prev_tab' && event.action !== 'next_tab') return false;
    const index = settingsTabs.indexOf(tab);
    const delta = event.action === 'next_tab' ? 1 : -1;
    const next = settingsTabs[(index + delta + settingsTabs.length) % settingsTabs.length];
    setTab(next);
    return true;
  });

  async function account(command: string, id: string) {
    try {
      onSession(await call<Session>(command, { id }));
    } catch (e) {
      notify(message(e));
    }
  }
  const style = preferences.subtitles;
  const uiScale = uiScaleOption(preferences.ui_scale);
  const activeTheme = resolveColorTheme(preferences.color_theme);
  const gamepadEnabled = preferences.gamepad_enabled ?? true;
  const gamepadHints = preferences.gamepad_hints ?? true;
  const gamepadPrompts: ControllerPromptPreference = preferences.gamepad_prompts ?? 'auto';
  const activePromptLabel =
    promptModes.find((mode) => mode.value === gamepadPrompts)?.label ?? 'Auto';
  const previewHints: ControlHint[] = [
    { glyph: 'confirm', label: 'Select' },
    { glyph: 'bumpers', label: 'Tabs' },
    { glyph: 'secondary', label: 'Search' },
    { glyph: 'back', label: 'Back' },
  ];
  const edit = (patch: Partial<SubtitleStyle>) =>
    onPreferences({ ...preferences, subtitles: { ...style, ...patch } });
  const setUiScale = (level: number) =>
    onPreferences({ ...preferences, ui_scale: clampUiScale(level) });
  const setColorTheme = (color_theme: ColorThemeId) =>
    onPreferences({ ...preferences, color_theme });
  return (
    <section className="page settings">
      <header className="page-header">
        <h1>Settings</h1>
      </header>
      <ChoiceList
        values={[...settingsTabs]}
        active={tab}
        onChange={(value) => setTab(value as (typeof settingsTabs)[number])}
      />
      {tab === 'Accounts' && (
        <div className="settings-content">
          <div className="settings-heading">
            <div>
              <h2>Jellyfin accounts</h2>
              <p className="settings-note">Switch profiles, add servers, or trigger a library refresh.</p>
            </div>
            <AddAccount action={add} />
          </div>
          <div className="settings-panel">
            <ul className="settings-list">
              {profiles.map((p) => (
                <li key={p.id}>
                  <div>
                    <strong>
                      {p.user} <span className="dim">on {p.server_name}</span>
                    </strong>
                    <small>{p.server}</small>
                  </div>
                  <div className="actions" data-focus-row>
                    {p.id === profile.id ? (
                      <span className="active-account">
                        <Check />
                        Active
                      </span>
                    ) : (
                      <button className="pill secondary" onClick={() => void account('select_profile', p.id)}>
                        Switch
                      </button>
                    )}
                    <button
                      className="icon-button"
                      aria-label={`Remove ${p.user} from ${p.server_name}`}
                      onClick={() => setRemove(p)}
                    >
                      <Trash2 />
                    </button>
                  </div>
                </li>
              ))}
            </ul>
          </div>
          {remove && (
            <div className="confirm" role="alert">
              <p>Remove {remove.user} and this account’s local downloads?</p>
              <button className="pill secondary" onClick={() => setRemove(null)}>
                Cancel
              </button>
              <button
                className="pill primary"
                onClick={() => {
                  void account('remove_profile', remove.id);
                  setRemove(null);
                }}
              >
                Remove account
              </button>
            </div>
          )}
          <div className="pair-promo-card">
            <div className="pair-promo-copy">
              <div className="pair-promo-icon">
                <Smartphone />
              </div>
              <div>
                <h3>Pair Android phone</h3>
                <p className="settings-note">
                  Scan a QR code from Findroid on Android to sync your active Jellyfin profile and Seerr connection in one step.
                </p>
              </div>
            </div>
            <button
              className="pill primary"
              data-focus-id="settings-pair-qr"
              disabled={pairingBusy}
              onClick={() => void openPairingQr()}
            >
              <QrCode />
              {pairingBusy ? 'Generating…' : 'Show pairing QR'}
            </button>
          </div>
          {profile.admin && (
            <div className="settings-footer-action">
              <button
                className="pill secondary"
                disabled={scanning}
                onClick={async () => {
                  setScanning(true);
                  try {
                    await call('scan_library');
                    notify('Library scan started.');
                  } catch (e) {
                    notify(message(e));
                  } finally {
                    setScanning(false);
                  }
                }}
              >
                <RefreshCw />
                {scanning ? 'Starting scan…' : 'Scan library'}
              </button>
            </div>
          )}
        </div>
      )}
      {tab === 'Interface' && (
        <div className="settings-content">
          <div className="settings-heading">
            <div>
              <h2>Color theme</h2>
              <p className="settings-note">
                Choose a signature cinema palette for Findroid’s surfaces, buttons, and player controls.
              </p>
            </div>
            <button
              className="pill secondary"
              disabled={activeTheme.id === defaultColorTheme}
              onClick={() => setColorTheme(defaultColorTheme)}
            >
              <RotateCcw />
              Reset
            </button>
          </div>
          <div className="theme-grid" role="radiogroup" aria-label="Color theme">
            {colorThemes.map((t) => {
              const selected = activeTheme.id === t.id;
              return (
                <button
                  key={t.id}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  className={'theme-card' + (selected ? ' is-selected' : '')}
                  onClick={() => setColorTheme(t.id)}
                >
                  <div
                    className="theme-preview"
                    style={{ background: t.bg, borderColor: t.surface }}
                    aria-hidden="true"
                  >
                    <div className="theme-preview-bar" style={{ background: t.surface }}>
                      <span className="theme-preview-dot" style={{ background: t.accent }} />
                      <span className="theme-preview-line" />
                    </div>
                    <div className="theme-preview-hero">
                      <span
                        className="theme-preview-pill"
                        style={{ background: t.accent, color: t.onAccent }}
                      />
                      <span
                        className="theme-preview-pill ghost"
                        style={{ background: t.surface }}
                      />
                    </div>
                    <div className="theme-preview-track" style={{ background: t.surface }}>
                      <span className="theme-preview-fill" style={{ background: t.accent }} />
                    </div>
                  </div>
                  <div className="theme-meta">
                    <div className="theme-meta-head">
                      <strong>{t.name}</strong>
                      {selected ? (
                        <span className="theme-check" aria-hidden="true">
                          <Check />
                        </span>
                      ) : (
                        <span
                          className="theme-swatch-dot"
                          style={{ background: t.accent }}
                          aria-hidden="true"
                        />
                      )}
                    </div>
                    <small>{t.tagline}</small>
                  </div>
                </button>
              );
            })}
          </div>
          <div className="settings-heading">
            <div>
              <h2>UI scale</h2>
              <p className="settings-note">
                Scale the interface between a compact desktop layout and a large TV view.
              </p>
            </div>
            <button
              className="pill secondary"
              disabled={uiScale.level === defaultUiScale}
              onClick={() => setUiScale(defaultUiScale)}
            >
              <RotateCcw />
              Reset
            </button>
          </div>
          <div className="scale-panel">
            <div className="scale-summary">
              <div className="scale-current">
                <strong>{uiScale.label}</strong>
                <span>{uiScale.description}</span>
              </div>
              <span className="scale-badge">
                Level {uiScale.level} of {uiScaleLevels.length}
              </span>
            </div>
            <div className="scale-slider-group">
              <div className="scale-ends" aria-hidden="true">
                <span className="scale-end">
                  <Monitor />
                  Desktop
                </span>
                <span className="scale-end">
                  TV
                  <Tv />
                </span>
              </div>
              <input
                className="scale-range"
                type="range"
                min={1}
                max={uiScaleLevels.length}
                step={1}
                value={uiScale.level}
                aria-label="UI scale"
                aria-valuetext={`${uiScale.label} (level ${uiScale.level} of ${uiScaleLevels.length})`}
                onChange={(e) => setUiScale(Number(e.target.value))}
              />
            </div>
            <div className="scale-stops" data-focus-row>
              {uiScaleLevels.map((option) => (
                <button
                  key={option.level}
                  type="button"
                  className="scale-stop"
                  aria-pressed={option.level === uiScale.level}
                  onClick={() => setUiScale(option.level)}
                >
                  <span className="scale-pip" aria-hidden="true" />
                  <span>{option.label}</span>
                </button>
              ))}
            </div>
          </div>
        </div>
      )}
      {tab === 'Controller' && (
        <div className="settings-content">
          <div className="settings-heading">
            <div>
              <h2>Controller</h2>
              <p className="settings-note">
                Navigate Findroid and control playback natively with Xbox or PlayStation controllers on Linux.
              </p>
            </div>
          </div>
          <div className="settings-panel settings-stack">
            <button
              type="button"
              className="seerr-address-mode settings-switch-row"
              role="switch"
              aria-checked={gamepadEnabled}
              onClick={() => onPreferences({ ...preferences, gamepad_enabled: !gamepadEnabled })}
            >
              <span className="settings-switch-copy">
                <strong>Enable controller support</strong>
                <small>Listen for USB and Bluetooth gamepads when Findroid is focused.</small>
              </span>
              <span className="seerr-switch" aria-hidden="true">
                <span />
              </span>
            </button>
            <div className="controller-status-block settings-switch-divider">
              <div className="controller-status-header">
                <strong>Connected controllers</strong>
                <span
                  className={
                    'controller-state-badge' +
                    (gamepadStatus.controllers.length > 0 && gamepadEnabled ? ' is-live' : '')
                  }
                >
                  <span className="controller-dot" aria-hidden="true" />
                  {!gamepadStatus.available
                    ? 'Unavailable'
                    : gamepadStatus.controllers.length > 0
                      ? `${gamepadStatus.controllers.length} connected`
                      : 'None connected'}
                </span>
              </div>
              {gamepadStatus.error ? (
                <p className="controller-empty-note error">{gamepadStatus.error}</p>
              ) : gamepadStatus.controllers.length > 0 ? (
                <ul className="controller-device-list">
                  {gamepadStatus.controllers.map((device) => (
                    <li key={device.id}>
                      <span className="controller-device-name">
                        <Gamepad2 aria-hidden="true" />
                        <span>{device.name}</span>
                      </span>
                      <span className="controller-style-tag">
                        {device.style === 'playstation' ? 'PlayStation' : 'Xbox'}
                        {gamepadStatus.active_id === device.id ? ' · Active' : ''}
                      </span>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="controller-empty-note">
                  Connect an Xbox or PlayStation controller over USB or Bluetooth. Prompts appear automatically
                  in the bottom-right corner once detected.
                </p>
              )}
            </div>
          </div>
          <div className={'settings-panel settings-stack' + (!gamepadEnabled ? ' is-muted' : '')}>
            <div>
              <strong>Button icons</strong>
              <p className="controller-field-note">
                Auto matches the active controller’s icons (currently{' '}
                {controllerStyle === 'playstation' ? 'PlayStation' : 'Xbox'}).
              </p>
              <ChoiceList
                values={promptModes.map((mode) => mode.label)}
                active={activePromptLabel}
                onChange={(label) => {
                  const chosen = promptModes.find((mode) => mode.label === label)?.value ?? 'auto';
                  onPreferences({ ...preferences, gamepad_prompts: chosen });
                }}
              />
            </div>
            <button
              type="button"
              className="seerr-address-mode settings-switch-row settings-switch-divider"
              role="switch"
              disabled={!gamepadEnabled}
              aria-checked={gamepadHints}
              onClick={() => onPreferences({ ...preferences, gamepad_hints: !gamepadHints })}
            >
              <span className="settings-switch-copy">
                <strong>Show bottom-right control hints</strong>
                <small>Display a minimal Steam-style shortcut pill when a controller is connected.</small>
              </span>
              <span className="seerr-switch" aria-hidden="true">
                <span />
              </span>
            </button>
            <div className="controller-preview-box settings-switch-divider">
              <span className="controller-preview-label">Bottom-right bar preview</span>
              <GamepadBar inline hints={previewHints} style={controllerStyle} />
            </div>
          </div>
          <div className="settings-panel">
            <strong className="controller-guide-heading">Controls layout</strong>
            <div className="controller-map-grid">
              {controllerGuide.map((entry) => (
                <div className="controller-map-row" key={entry.action}>
                  <span className="controller-map-glyph">
                    <GamepadGlyph glyph={entry.glyph} style={controllerStyle} />
                  </span>
                  <div className="controller-map-copy">
                    <strong>{entry.action}</strong>
                    <small>{entry.detail}</small>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
      {tab === 'Home' && (
        <div className="settings-content">
          <div className="settings-heading">
            <div>
              <h2>Home shelves</h2>
              <p className="settings-note">Choose which shelves appear on Home and adjust their order.</p>
            </div>
          </div>
          <RowOrder
            rows={preferences.rows}
            hidden={preferences.hidden_rows}
            onChange={(rows) => onPreferences({ ...preferences, rows })}
            onToggle={(row) =>
              onPreferences({
                ...preferences,
                hidden_rows: preferences.hidden_rows.includes(row)
                  ? preferences.hidden_rows.filter((i) => i !== row)
                  : [...preferences.hidden_rows, row],
              })
            }
          />
        </div>
      )}
      {tab === 'Playback' && (
        <div className="settings-content">
          <div className="settings-heading">
            <div>
              <h2>Playback</h2>
              <p className="settings-note">Set your default stream bitrate and intro behavior.</p>
            </div>
          </div>
          <div className="settings-panel settings-stack">
            <div>
              <strong>Streaming quality</strong>
              <ChoiceList
                values={qualityOptions.map(qualityLabel)}
                active={qualityLabel(preferences.quality)}
                onChange={(label) =>
                  onPreferences({
                    ...preferences,
                    quality: qualityOptions.find((q) => qualityLabel(q) === label) ?? 0,
                  })
                }
              />
            </div>
            <button
              type="button"
              className="seerr-address-mode settings-switch-row settings-switch-divider"
              role="switch"
              aria-checked={preferences.skip_intro}
              onClick={() => onPreferences({ ...preferences, skip_intro: !preferences.skip_intro })}
            >
              <span className="settings-switch-copy">
                <strong>Automatically skip intros</strong>
                <small>Jump past marked intro segments when watching series.</small>
              </span>
              <span className="seerr-switch" aria-hidden="true">
                <span />
              </span>
            </button>
          </div>
        </div>
      )}
      {tab === 'Subtitles' && (
        <div className="settings-content captions-settings">
          <div>
            <h2>Subtitle style</h2>
            <ChoiceList
              values={Object.keys(subtitlePresets)}
              active={
                Object.entries(subtitlePresets).find(([, s]) =>
                  Object.entries(s).every(([key, value]) => style[key as keyof SubtitleStyle] === value),
                )?.[0] ?? ''
              }
              onChange={(name) => onPreferences({ ...preferences, subtitles: subtitlePresets[name] })}
            />
            <div className="caption-preview" aria-label="Live subtitle preview">
              <span style={captionCss(style)}>We’re just getting started.</span>
            </div>
          </div>
          <div className="settings-panel caption-fields">
            <div className="font-options">
              <strong>Font</strong>
              <ChoiceList
                values={['Sans serif', 'Serif', 'Monospace']}
                active={
                  style.font === 'monospace' ? 'Monospace' : style.font === 'serif' ? 'Serif' : 'Sans serif'
                }
                onChange={(name) =>
                  edit({
                    font: name === 'Monospace' ? 'monospace' : name === 'Serif' ? 'serif' : 'sans-serif',
                  })
                }
              />
            </div>
            {(
              [
                ['Size', 'size', 75, 200],
                ['Text opacity', 'opacity', 0, 100],
                ['Background opacity', 'background_opacity', 0, 100],
                ['Stroke width', 'width', 0, 6],
              ] as const
            ).map(([label, key, min, max]) => (
              <label key={key}>
                {label}
                <input
                  type="range"
                  min={min}
                  max={max}
                  value={style[key]}
                  onChange={(e) => edit({ [key]: +e.target.value })}
                />
                <span>
                  {style[key]}
                  {key !== 'width' && '%'}
                </span>
              </label>
            ))}
            {(
              [
                ['Text color', 'color'],
                ['Background color', 'background'],
                ['Stroke color', 'stroke'],
              ] as const
            ).map(([label, key]) => (
              <label key={key}>
                {label}
                <input type="color" value={style[key]} onChange={(e) => edit({ [key]: e.target.value })} />
              </label>
            ))}
          </div>
        </div>
      )}
      {pairing && (
        <div
          className="pair-modal"
          role="dialog"
          aria-modal="true"
          aria-label="Pair Android phone"
          data-focus-scope="active"
          onClick={(e) => {
            if (e.target === e.currentTarget) setPairing(null);
          }}
        >
          <section className="pair-sheet">
            <header className="pair-sheet-head">
              <div>
                <h2>
                  <QrCode />
                  Pair Android phone
                </h2>
                <p className="settings-note">
                  Scan with Findroid on Android to transfer your active profile automatically.
                </p>
              </div>
              <div className="pair-sheet-head-actions">
                <span className="pair-timer">
                  Auto-hides in {Math.floor(pairSeconds / 60)}:{String(pairSeconds % 60).padStart(2, '0')}
                </span>
                <button className="quiet" data-initial onClick={() => setPairing(null)}>
                  Done
                </button>
              </div>
            </header>
            <div className="pair-sheet-body">
              <div className="pair-qr-stage">
                <div className="pair-qr-frame">
                  <img
                    src={`data:image/svg+xml;charset=utf-8,${encodeURIComponent(pairing.svg)}`}
                    alt="Findroid mobile pairing QR code"
                  />
                </div>
                <span className="pair-security-note">
                  <ShieldCheck />
                  Contains active login tokens — scan only on your own device
                </span>
              </div>
              <div className="pair-details">
                {pairing.suggested_hosts.length > 0 && (
                  <div className="pair-sync-group">
                    <span className="pair-sync-label">Address for phone</span>
                    <div className="pair-host-pills" data-focus-row>
                      {pairing.suggested_hosts.map((opt) => (
                        <button
                          key={opt.host}
                          className={
                            'pair-host-pill' + (pairing.active_host === opt.host ? ' is-active' : '')
                          }
                          disabled={pairingBusy}
                          onClick={() => void openPairingQr(opt.host)}
                        >
                          <strong>{opt.label}</strong>
                          <span>{opt.host}</span>
                        </button>
                      ))}
                    </div>
                  </div>
                )}
                <div className="pair-sync-group">
                  <span className="pair-sync-label">Included in this code</span>
                  <div className="pair-sync-item is-ready">
                    <Check />
                    <div>
                      <strong>Jellyfin · {pairing.user_name}</strong>
                      <small>
                        {pairing.server_name} · {pairing.server_url}
                      </small>
                    </div>
                  </div>
                  <div className={'pair-sync-item' + (pairing.has_seerr ? ' is-ready' : ' is-muted')}>
                    <Check />
                    <div>
                      <strong>
                        {pairing.has_seerr
                          ? `Seerr · ${pairing.seerr_user || 'Connected'}`
                          : 'Seerr · Not connected'}
                      </strong>
                      <small>
                        {pairing.has_seerr
                          ? pairing.seerr_url
                          : 'Connect Seerr in Discover if you want it synced too.'}
                      </small>
                    </div>
                  </div>
                </div>
                <ol className="pair-steps">
                  <li>Open <strong>Findroid</strong> on your Android phone.</li>
                  <li>Tap <strong>Pair with QR</strong> in Setup or Settings.</li>
                  <li>Point your camera at the code to sync instantly.</li>
                </ol>
                <div className="pair-actions" data-focus-row>
                  <button
                    className="pill secondary"
                    onClick={async () => {
                      try {
                        await navigator.clipboard.writeText(pairing.code);
                        setPairCopied(true);
                        window.setTimeout(() => setPairCopied(false), 2500);
                      } catch {
                        notify('Could not copy pairing code.');
                      }
                    }}
                  >
                    {pairCopied ? <Check /> : <Copy />}
                    {pairCopied ? 'Copied code' : 'Copy pairing code'}
                  </button>
                  <button className="pill secondary" onClick={() => setPairSeconds(120)}>
                    <RefreshCw />
                    Keep open
                  </button>
                </div>
              </div>
            </div>
          </section>
        </div>
      )}
    </section>
  );
}
