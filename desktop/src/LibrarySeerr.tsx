import { useCallback, useEffect, useMemo, useState } from 'react';
import { ArrowRight, Check, Compass, Plus } from 'lucide-react';
import { Artwork } from './Theater';
import { DetailSummary, SeerrMetadata } from './SeerrMetadata';
import {
  activeSeason,
  mediaStatus,
  requestStatus,
  seasonLabel,
  seasonsOf,
  seerrArt,
  SeerrConfirm,
  type Connection,
  type QualityChoice,
  type SeerrSeasonEntry,
  type Title,
} from './Seerr';
import { call, message, tmdbIdOf, type Item } from './model';

export type LibrarySeerrMatch = {
  connection: Connection;
  title: Title;
};

export function useLibrarySeerr(item: Item, ready: boolean) {
  const [match, setMatch] = useState<LibrarySeerrMatch | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const kind = item.Type === 'Series' ? 'tv' : item.Type === 'Movie' ? 'movie' : null;
  const tmdbId = tmdbIdOf(item);
  const name = item.Name;
  const year = item.ProductionYear ?? null;

  useEffect(() => {
    if (!kind || !ready) {
      setMatch(null);
      setLoading(false);
      setError('');
      return;
    }
    let live = true;
    setLoading(true);
    setError('');
    void call<LibrarySeerrMatch | null>('seerr_match', { kind, tmdbId, name, year })
      .then((result) => {
        if (live) setMatch(result);
      })
      .catch((reason) => {
        if (live) setError(message(reason));
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [kind, ready, tmdbId, name, year, attempt]);

  const refreshTitle = useCallback(async () => {
    if (!match) return;
    try {
      const updated = await call<Title>('seerr_title', {
        kind: match.title.mediaType,
        id: match.title.id,
      });
      setMatch((old) => (old ? { ...old, title: updated } : old));
    } catch {
      // Keep current state if refresh fails after a successful request.
    }
  }, [match]);

  return {
    match,
    loading,
    error,
    retry: () => setAttempt((value) => value + 1),
    refreshTitle,
  };
}

type MergedSeason =
  | { kind: 'library'; seasonNumber: number; item: Item; seerr?: SeerrSeasonEntry }
  | { kind: 'seerr'; seasonNumber: number; seerr: SeerrSeasonEntry };

function sortSeasonNumber(a: number, b: number) {
  if (a === b) return 0;
  if (a === 0) return 1;
  if (b === 0) return -1;
  return a - b;
}

export function mergeShowSeasons(jellyfinSeasons: Item[], seerr: LibrarySeerrMatch): MergedSeason[] {
  const seerrList = seasonsOf(seerr.title, seerr.connection.specials);
  const seerrByNumber = new Map(seerrList.map((season) => [season.seasonNumber, season]));
  const libraryNumbers = new Set<number>();
  const entries: MergedSeason[] = [];

  for (const item of jellyfinSeasons) {
    const number = item.IndexNumber ?? -1;
    if (number >= 0) libraryNumbers.add(number);
    entries.push({
      kind: 'library',
      seasonNumber: number,
      item,
      seerr: number >= 0 ? seerrByNumber.get(number) : undefined,
    });
  }

  for (const season of seerrList) {
    if (!libraryNumbers.has(season.seasonNumber)) {
      entries.push({
        kind: 'seerr',
        seasonNumber: season.seasonNumber,
        seerr: season,
      });
    }
  }

  return entries.sort((a, b) => sortSeasonNumber(a.seasonNumber, b.seasonNumber));
}

export function CombinedSeasonsSection({
  jellyfinSeasons,
  seerr,
  onOpenSeason,
  onRefreshSeerr,
  onOpenDiscover,
  notify,
}: {
  jellyfinSeasons: Item[];
  seerr: LibrarySeerrMatch;
  onOpenSeason: (item: Item) => void;
  onRefreshSeerr: () => Promise<void>;
  onOpenDiscover: () => void;
  notify: (text: string) => void;
}) {
  const merged = useMemo(() => mergeShowSeasons(jellyfinSeasons, seerr), [jellyfinSeasons, seerr]);
  const blocked = seerr.title.mediaInfo?.status === 6;
  const missingEntries = useMemo(
    () => merged.filter((entry): entry is Extract<MergedSeason, { kind: 'seerr' }> => entry.kind === 'seerr'),
    [merged],
  );
  const requestableSeasons = useMemo(
    () =>
      blocked
        ? []
        : missingEntries
            .filter((entry) => !activeSeason(entry.seerr.status))
            .map((entry) => entry.seasonNumber),
    [blocked, missingEntries],
  );

  const [chosen, setChosen] = useState<number[]>(requestableSeasons);
  const [confirmSeasons, setConfirmSeasons] = useState<number[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [receipt, setReceipt] = useState<number>();

  useEffect(() => {
    setChosen(requestableSeasons);
  }, [requestableSeasons.join(',')]);

  const chooseSeasons = seerr.connection.partial;
  const hasMissing = missingEntries.length > 0;

  async function sendRequest(seasons: number[], quality?: QualityChoice) {
    if (busy) return;
    setConfirmSeasons(null);
    setBusy(true);
    setError('');
    try {
      const sorted = [...seasons].sort((a, b) => a - b);
      const result = await call<{ status: number }>('seerr_request', {
        kind: 'tv',
        id: seerr.title.id,
        seasons: sorted,
        quality,
      });
      setReceipt(result.status ?? 0);
      notify(
        chooseSeasons && sorted.length
          ? `Requested ${sorted.map(seasonLabel).join(', ')} on Seerr.`
          : 'Series request sent to Seerr.',
      );
      await onRefreshSeerr();
    } catch (reason) {
      setError(message(reason));
    } finally {
      setBusy(false);
    }
  }

  function requestSingle(seasonNumber: number) {
    setError('');
    setReceipt(undefined);
    setConfirmSeasons(chooseSeasons ? [seasonNumber] : []);
  }

  function requestSelected() {
    if (chooseSeasons && !chosen.length) return;
    setError('');
    setReceipt(undefined);
    setConfirmSeasons(chooseSeasons ? chosen : []);
  }

  const buttonLabel = !chooseSeasons
    ? 'Request missing seasons'
    : chosen.length === 1
      ? `Request ${seasonLabel(chosen[0])}`
      : `Request ${chosen.length} seasons`;

  return (
    <>
      {merged.length > 0 && (
        <section className="shelf">
          <h2>Seasons</h2>
          <div className="shelf-track" data-focus-row>
            {merged.map((entry) => {
              if (entry.kind === 'library') {
                const { item } = entry;
                return (
                  <button
                    key={item.Id}
                    className="tile"
                    data-focus-id={'Seasons:' + item.Id}
                    onClick={() => onOpenSeason(item)}
                  >
                    <div className="tile-image">
                      <Artwork key={item.Poster || item.Frame} src={item.Poster || item.Frame} />
                      {hasMissing && (
                        <span className="seerr-status is-good library-seerr-badge">In library</span>
                      )}
                    </div>
                    <span className="tile-title">{item.Name}</span>
                  </button>
                );
              }
              const { seerr: season } = entry;
              const canRequest = !blocked && !activeSeason(season.status);
              const badge = blocked
                ? mediaStatus[6]
                : canRequest
                  ? 'Request'
                  : mediaStatus[season.status] || 'Requested';
              const poster = seerrArt(season.posterPath) ?? seerrArt(seerr.title.posterPath);
              const title = season.name || seasonLabel(season.seasonNumber);
              const subtitle = [
                season.episodeCount ? `${season.episodeCount} episodes` : '',
                canRequest ? 'Not in library' : badge,
              ]
                .filter(Boolean)
                .join(' · ');
              return (
                <button
                  key={'seerr-season-' + season.seasonNumber}
                  className={'tile library-seerr-tile' + (canRequest ? ' is-requestable' : '')}
                  data-focus-id={'SeerrSeason:' + season.seasonNumber}
                  disabled={!canRequest || busy}
                  onClick={() => requestSingle(season.seasonNumber)}
                >
                  <div className="tile-image">
                    <Artwork src={poster} />
                    <span className={'seerr-status library-seerr-badge' + (canRequest ? ' is-request' : '')}>
                      {canRequest && <Plus size={12} aria-hidden="true" />}
                      {badge}
                    </span>
                  </div>
                  <span className="tile-title">{title}</span>
                  {subtitle && <span className="tile-meta">{subtitle}</span>}
                </button>
              );
            })}
          </div>
        </section>
      )}
      {(requestableSeasons.length > 0 || receipt !== undefined || error) && (
        <section className="library-seerr-bar">
          <div className="library-seerr-bar-head">
            <div>
              <h3>
                <Compass size={18} aria-hidden="true" /> More seasons on Seerr
              </h3>
              <p className="seerr-hint">
                {requestableSeasons.length > 0
                  ? `${requestableSeasons.length} ${requestableSeasons.length === 1 ? 'season is' : 'seasons are'} not in your library yet.`
                  : 'All available seasons have been requested.'}
              </p>
            </div>
            {requestableSeasons.length > 0 && (
              <button
                className="pill primary"
                disabled={busy || (chooseSeasons && !chosen.length)}
                onClick={requestSelected}
              >
                {busy ? 'Sending request…' : buttonLabel} <ArrowRight />
              </button>
            )}
          </div>
          {chooseSeasons && requestableSeasons.length > 1 && (
            <div className="choice-list seerr-season-list" data-focus-row>
              {requestableSeasons.map((number) => {
                const pressed = chosen.includes(number);
                return (
                  <button
                    key={number}
                    className="choice"
                    aria-pressed={pressed}
                    disabled={busy}
                    onClick={() =>
                      setChosen((list) =>
                        pressed ? list.filter((n) => n !== number) : [...list, number],
                      )
                    }
                  >
                    {pressed ? <Check /> : <span className="seerr-check" />}
                    {seasonLabel(number)}
                  </button>
                );
              })}
            </div>
          )}
          {error && (
            <p className="seerr-error" role="alert">
              {error}
            </p>
          )}
          {receipt !== undefined && (
            <div className="seerr-receipt" role="status">
              <Check />
              <div>
                <strong>Request sent</strong>
                <p>{requestStatus[receipt] ?? requestStatus[0]}</p>
              </div>
              <button className="pill secondary" onClick={onOpenDiscover}>
                Open Discover <ArrowRight />
              </button>
            </div>
          )}
        </section>
      )}
      {confirmSeasons && (
        <SeerrConfirm
          title={seerr.title}
          selection={
            chooseSeasons && confirmSeasons.length
              ? [...confirmSeasons]
                  .sort((a, b) => a - b)
                  .map(seasonLabel)
                  .join(', ')
              : 'All seasons'
          }
          cancel={() => setConfirmSeasons(null)}
          send={(quality) => void sendRequest(confirmSeasons, quality)}
        />
      )}
    </>
  );
}

export function LibrarySeerrSection({
  seerr,
  loading,
  error,
  retry,
  openTitle,
}: {
  seerr: LibrarySeerrMatch | null;
  loading: boolean;
  error: string;
  retry: () => void;
  openTitle: (title: Title, connection: Connection) => void;
}) {
  if (!seerr && !loading && !error) return null;
  const status = seerr?.title.mediaInfo?.status ?? 0;
  return (
    <div className="library-seerr-section">
      <div className="library-seerr-divider">
        <div className="library-seerr-heading">
          <h2>
            <Compass size={20} aria-hidden="true" /> From Seerr
          </h2>
          {seerr && mediaStatus[status] && (
            <span className={status === 5 ? 'seerr-status is-good' : 'seerr-status'}>
              {mediaStatus[status]}
            </span>
          )}
        </div>
        {seerr && <DetailSummary title={seerr.title} />}
        {loading && !seerr && (
          <p className="seerr-hint" role="status">
            Loading Seerr details…
          </p>
        )}
        {error && !seerr && (
          <div className="seerr-supplement-error">
            <p>Couldn’t load Seerr details: {error}</p>
            <button className="pill secondary" onClick={retry}>
              Retry Seerr
            </button>
          </div>
        )}
      </div>
      {seerr && (
        <SeerrMetadata
          title={seerr.title}
          open={(next) => openTitle(next, seerr.connection)}
        />
      )}
    </div>
  );
}
