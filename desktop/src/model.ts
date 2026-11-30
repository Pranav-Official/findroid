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
export interface Preferences {
  rows: string[];
  hidden_rows: string[];
  subtitles: SubtitleStyle;
  quality: number;
  skip_intro: boolean;
}
export interface Session {
  active: string | null;
  profiles: Profile[];
  preferences: Preferences | null;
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
export interface Stream {
  url: string;
  source?: string;
  session?: string;
  method: 'DirectPlay' | 'Transcode';
  tracks: { index: number; kind: 'audio' | 'subtitle'; label: string; url?: string }[];
  segments: { Type: string; StartTicks: number; EndTicks: number }[];
}
export const call = <T>(name: string, args?: Record<string, unknown>) => invoke<T>(name, args);
export const message = (e: unknown) => (e instanceof Error ? e.message : String(e));
export const seconds = (ticks?: number) => (ticks || 0) / 10_000_000;
export const isVideo = (item: Item) => ['Movie', 'Episode', 'Video'].includes(item.Type);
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
