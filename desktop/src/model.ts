import { invoke } from '@tauri-apps/api/core';

export interface Item {
  Id: string;
  Name: string;
  Type: string;
  Overview?: string;
  SeriesName?: string;
  SeriesId?: string;
  ParentId?: string;
  IndexNumber?: number;
  ParentIndexNumber?: number;
  ProductionYear?: number;
  OfficialRating?: string;
  CommunityRating?: number;
  RunTimeTicks?: number;
  ChildCount?: number;
  Genres?: string[];
  Poster?: string;
  Backdrop?: string;
  Frame?: string;
  People?: Item[];
  Role?: string;
  ProviderIds?: Record<string, string>;
  UserData?: {
    Played?: boolean;
    IsFavorite?: boolean;
    PlaybackPositionTicks?: number;
    PlayedPercentage?: number;
  };
  OfflinePosition?: number;
  OfflineBytes?: number;
}
export interface Profile {
  id: string;
  server: string;
  server_name: string;
  user: string;
  admin: boolean;
}
export interface SubtitleStyle {
  font: string;
  size: number;
  color: string;
  opacity: number;
  background: string;
  background_opacity: number;
  stroke: string;
  width: number;
}
export type ControllerStyle = 'xbox' | 'playstation';
export type ControllerPromptPreference = 'auto' | ControllerStyle;

export interface ConnectedGamepad {
  id: number;
  name: string;
  style: ControllerStyle;
  vendor_id: number | null;
  product_id: number | null;
}

export interface GamepadStatus {
  available: boolean;
  enabled: boolean;
  active_id: number | null;
  active_style: ControllerStyle | null;
  controllers: ConnectedGamepad[];
  error: string | null;
}

export type GamepadAction =
  | 'up'
  | 'down'
  | 'left'
  | 'right'
  | 'confirm'
  | 'back'
  | 'secondary'
  | 'tertiary'
  | 'prev_tab'
  | 'next_tab'
  | 'page_up'
  | 'page_down'
  | 'menu'
  | 'fullscreen';

export interface GamepadActionEvent {
  action: GamepadAction;
  style: ControllerStyle;
  repeat: boolean;
  controller: string;
}

export interface Preferences {
  rows: string[];
  hidden_rows: string[];
  subtitles: SubtitleStyle;
  quality: number;
  skip_intro: boolean;
  ui_scale: number;
  gamepad_enabled: boolean;
  gamepad_prompts: ControllerPromptPreference;
  gamepad_hints: boolean;
}
export interface Session {
  active: string | null;
  profiles: Profile[];
  preferences: Preferences | null;
  fullscreen?: boolean;
}
export interface Home {
  libraries: Item[];
  resume: Item[];
  next: Item[];
  latest: Item[];
  later: Item[];
  suggestions: Item[];
}
export interface Details {
  item: Item;
  children: Item[];
}
export interface Page {
  total: number | null;
  items: Item[];
}
export interface Downloads {
  items: Item[];
  inflight: { id: string; received: number; total: number | null }[];
}
export interface Chapter {
  name: string;
  start: number;
}
export interface Trickplay {
  width: number;
  height: number;
  tileWidth: number;
  tileHeight: number;
  thumbnailCount: number;
  interval: number;
  urlTemplate: string;
}
export interface RemoteSession {
  id: string;
  device_id: string;
  device_name: string;
  client: string;
  user_name: string;
  supports_remote: boolean;
  is_paused: boolean;
  is_muted: boolean;
  volume: number | null;
  position_ticks: number | null;
  now_playing: Item | null;
}
export interface IncomingPlay {
  item: Item;
  start_position_ticks: number | null;
  audio_stream_index: number | null;
  subtitle_stream_index: number | null;
}
export interface IncomingPlaystate {
  command: string;
  seek_position_ticks: number | null;
}
export interface IncomingCommand {
  name: string;
  arguments: Record<string, unknown>;
}
export interface Stream {
  url: string;
  source?: string;
  session?: string;
  method: 'DirectPlay' | 'Transcode';
  tracks: { index: number; kind: 'audio' | 'subtitle'; label: string; url?: string }[];
  segments: { Type: string; StartTicks: number; EndTicks: number }[];
  chapters?: Chapter[];
  trickplay?: Trickplay | null;
}
export const call = <T>(name: string, args?: Record<string, unknown>) => invoke<T>(name, args);
export const message = (e: unknown) => (e instanceof Error ? e.message : String(e));
export const seconds = (ticks?: number) => (ticks || 0) / 10_000_000;
export const isVideo = (item: Item) => ['Movie', 'Episode', 'Video'].includes(item.Type);
export const tmdbIdOf = (item: Item): number | null => {
  const entry = Object.entries(item.ProviderIds ?? {}).find(([key]) => key.toLowerCase() === 'tmdb');
  if (!entry) return null;
  const parsed = Number.parseInt(entry[1], 10);
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null;
};
export const resumeAt = (item: Item) =>
  item.OfflinePosition ?? seconds(item.UserData?.PlaybackPositionTicks);
export const episode = (item: Item) =>
  item.Type === 'Episode'
    ? [
        item.SeriesName,
        item.ParentIndexNumber != null && item.IndexNumber != null
          ? `S${item.ParentIndexNumber} · E${item.IndexNumber}`
          : 'Episode',
      ]
        .filter(Boolean)
        .join(' · ')
    : '';
export const time = (s: number) => {
  const whole = Number.isFinite(s) ? Math.max(0, Math.floor(s)) : 0;
  const hours = Math.floor(whole / 3600);
  const minutes = Math.floor(whole / 60) % 60;
  return (
    (hours ? hours + ':' + String(minutes).padStart(2, '0') : minutes) +
    ':' +
    String(whole % 60).padStart(2, '0')
  );
};
export interface UiScaleLevel {
  level: 1 | 2 | 3 | 4 | 5;
  label: string;
  description: string;
  scale: number;
}
export const defaultUiScale = 3;
export const uiScaleLevels: readonly UiScaleLevel[] = [
  { level: 1, label: 'Compact', description: 'Compact desktop view with denser grids', scale: 0.6 },
  { level: 2, label: 'Desktop', description: 'Comfortable desktop layout', scale: 0.78 },
  { level: 3, label: 'Balanced', description: 'Default balance for desktop and couch', scale: 1 },
  { level: 4, label: 'Large', description: 'Larger text and cards for couch viewing', scale: 1.18 },
  { level: 5, label: 'TV', description: 'Large 10-foot TV interface', scale: 1.35 },
];
export const clampUiScale = (level?: number): UiScaleLevel['level'] => {
  const rounded = Math.round(level ?? defaultUiScale);
  if (rounded <= 1) return 1;
  if (rounded >= 5) return 5;
  return rounded as UiScaleLevel['level'];
};
export const uiScaleOption = (level?: number) => uiScaleLevels[clampUiScale(level) - 1];
export const qualityOptions = [0, 25, 12, 8, 4, 2, 1];
export const qualityLabel = (q: number) => (q ? `${q} Mbps` : 'Auto');
export const subtitleDefaults: SubtitleStyle = {
  font: 'sans-serif',
  size: 100,
  color: '#ffffff',
  opacity: 100,
  background: '#000000',
  background_opacity: 65,
  stroke: '#000000',
  width: 1,
};
export const subtitlePresets: Record<string, SubtitleStyle> = {
  Default: subtitleDefaults,
  Cinema: { ...subtitleDefaults, background_opacity: 0, width: 2 },
  Contrast: { ...subtitleDefaults, size: 125, background_opacity: 100, width: 0 },
  Amber: { ...subtitleDefaults, color: '#ffcb66', background_opacity: 0, width: 2 },
};

export interface HostOption {
  label: string;
  host: string;
}

export interface PairingQr {
  svg: string;
  code: string;
  server_name: string;
  server_url: string;
  user_name: string;
  has_seerr: boolean;
  seerr_user?: string | null;
  seerr_url?: string | null;
  active_host?: string | null;
  suggested_hosts: HostOption[];
}
