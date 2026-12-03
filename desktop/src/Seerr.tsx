import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type CSSProperties,
  type FormEvent,
  type ReactNode,
} from 'react';
import {
  ArrowLeft,
  ArrowRight,
  Check,
  ChevronDown,
  Compass,
  Keyboard as KeyboardIcon,
  Link2,
  Search,
  SlidersHorizontal,
  Star,
  X,
} from 'lucide-react';
import { focusTarget, isBackKey } from './focus';
import { FittedTitle } from './FittedTitle';
import { Artwork, Keyboard, StateMessage } from './Theater';
import { call, message } from './model';
import { SeerrFilters, filterCount, type Filters } from './SeerrFilters';
import { DetailSummary, SeerrMetadata, type RichMetadata } from './SeerrMetadata';

export type Kind = 'movie' | 'tv';
type Feed = 'trending' | Kind | 'requests';
export type Connection = {
  followJellyfin: boolean;
  port: number;
  address: string;
  name: string;
  partial: boolean;
  specials: boolean;
};
export type Season = {
  seasonNumber: number;
  status: number;
  episodeCount?: number;
  name?: string;
  posterPath?: string;
  airDate?: string;
};
export type SeerrSeasonEntry = {
  seasonNumber: number;
  status: number;
  episodeCount?: number;
  name?: string;
  posterPath?: string;
  airDate?: string;
};
type MemberRequest = {
  id: number;
  type: Kind;
  status: number;
  is4k?: boolean;
  seasons?: Season[];
  media: { tmdbId: number; mediaType?: Kind; status: number };
  titleInfo?: Title;
};
export type Title = RichMetadata & {
  id: number;
  mediaType: Kind;
  name?: string;
  title?: string;
  overview?: string;
  posterPath?: string;
  backdropPath?: string;
  keywords?: { id: number; name: string }[];
  releaseDate?: string;
  firstAirDate?: string;
  seasons?: Season[];
  mediaInfo?: { status: number; seasons?: Season[]; requests?: MemberRequest[] };
};
type TitlePage = { results: Title[]; totalPages: number };
type RequestPage = { results: MemberRequest[]; more: boolean; consumed: number };

type Quality = {
  serverId: number;
  defaultProfileId: number | null;
  profiles: { id: number; name: string }[];
};
export type QualityChoice = { serverId: number; profileId: number };

const feeds: { key: Feed; label: string }[] = [
  { key: 'trending', label: 'Trending' },
  { key: 'movie', label: 'Movies' },
  { key: 'tv', label: 'TV shows' },
  { key: 'requests', label: 'My requests' },
];
const quickGenres: Record<Kind, { id: string; label: string }[]> = {
  movie: [
    { id: '', label: 'All Movies' },
    { id: '28', label: 'Action' },
    { id: '878', label: 'Sci-Fi' },
    { id: '16', label: 'Animation' },
    { id: '53', label: 'Thriller' },
    { id: '18', label: 'Drama' },
    { id: '35', label: 'Comedy' },
    { id: '27', label: 'Horror' },
  ],
  tv: [
    { id: '', label: 'All TV' },
    { id: '10759', label: 'Action & Adventure' },
    { id: '10765', label: 'Sci-Fi & Fantasy' },
    { id: '16', label: 'Animation' },
    { id: '18', label: 'Drama' },
    { id: '35', label: 'Comedy' },
    { id: '9648', label: 'Mystery' },
  ],
};
const titleYear = (title: Title) => (title.releaseDate || title.firstAirDate)?.slice(0, 4) || '';
const titleRating = (title: Title) =>
  typeof title.voteAverage === 'number' && title.voteAverage > 0 ? title.voteAverage.toFixed(1) : '';
export const mediaStatus = [
  '',
  '',
  'Requested',
  'Processing',
  'Partially available',
  'In Jellyfin',
  'Blocked by Seerr',
];
export const requestStatus = ['Request sent', 'Awaiting approval', 'Approved', 'Declined', 'Failed', 'Completed'];
const nameOf = (title: Title) =>
  title.title || title.name || (title.mediaType === 'tv' ? 'TV show' : 'Movie');
const focusId = (title: Title) => 'seerr-' + title.mediaType + '-' + title.id;
export const seasonLabel = (number: number) => (number === 0 ? 'Specials' : 'Season ' + number);
const titleMeta = (title: Title) =>
  [title.mediaType === 'tv' ? 'TV show' : 'Movie', (title.releaseDate || title.firstAirDate)?.slice(0, 4)]
    .filter(Boolean)
    .join(' · ');
export const seerrArt = (path?: string, size = 'w500') =>
  path && /^\/[A-Za-z0-9_-]+\.(jpg|png|webp)$/.test(path)
    ? 'https://image.tmdb.org/t/p/' + size + path
    : undefined;
const art = seerrArt;
export const activeSeason = (status?: number) => status !== undefined && status >= 2 && status <= 5;

export function seasonsOf(title: Title, specials: boolean): SeerrSeasonEntry[] {
  const requested = new Set(
    title.mediaInfo?.requests
      ?.filter((request) => !request.is4k && [1, 2, 5].includes(request.status))
      .flatMap((request) => (request.seasons || []).filter((season) => [1, 2, 5].includes(season.status)))
      .map((season) => season.seasonNumber),
  );
  const available = new Map(
    title.mediaInfo?.seasons?.map((season) => [season.seasonNumber, season.status]),
  );
  return (title.seasons || [])
    .filter((season) => season.seasonNumber >= (specials ? 0 : 1) && (season.episodeCount ?? 1) > 0)
    .map((season) => {
      const existing = available.get(season.seasonNumber);
      return {
        seasonNumber: season.seasonNumber,
        episodeCount: season.episodeCount,
        name: season.name,
        posterPath: season.posterPath,
        airDate: season.airDate,
        status: activeSeason(existing) ? existing! : requested.has(season.seasonNumber) ? 2 : 0,
      };
    })
    .sort((a, b) => a.seasonNumber - b.seasonNumber);
}

export function Seerr({ username }: { username: string }) {
  const [connection, setConnection] = useState<Connection | null>();
  const [configuring, setConfiguring] = useState(false);
  const [connectionError, setConnectionError] = useState('');
  const [opening, setOpening] = useState(true);
  const [feed, setFeed] = useState<Feed>('trending');
  const [draft, setDraft] = useState('');
  const [filters, setFilters] = useState<{ movie: Filters; tv: Filters }>({ movie: {}, tv: {} });
  const [filterOpen, setFilterOpen] = useState(false);
  const activeFilters = feed === 'movie' || feed === 'tv' ? filters[feed] : undefined;
  const [query, setQuery] = useState('');
  const [keyboard, setKeyboard] = useState(false);
  const [titles, setTitles] = useState<Title[]>([]);
  const [requests, setRequests] = useState<MemberRequest[]>([]);
  const [more, setMore] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [selected, setSelected] = useState<{ title: Title; from: string }>();
  const restore = useRef<string>(undefined);
  const detailHistory = useRef<{ title: Title; from: string }[]>([]);
  const root = useRef<HTMLElement>(null);
  const pageEnd = useRef<HTMLDivElement>(null);
  const loading = useRef(false);
  const position = useRef(1);
  const sequence = useRef(0);

  function readConnection() {
    setOpening(true);
    setConnectionError('');
    void call<Connection | null>('seerr_connection')
      .then(setConnection)
      .catch((reason) => setConnectionError(message(reason)))
      .finally(() => setOpening(false));
  }
  useEffect(readConnection, []);

  const load = useCallback(
    async (append = false) => {
      if (append && loading.current) return;
      loading.current = true;
      const current = ++sequence.current;
      const page = append ? position.current : feed === 'requests' ? 0 : 1;
      if (!append) {
        root.current?.closest('.content')?.scrollTo(0, 0);
        setTitles([]);
        setRequests([]);
        setMore(false);
      }
      setBusy(true);
      setError('');
      try {
        if (feed === 'requests') {
          const result = await call<RequestPage>('seerr_requests', { offset: page });
          if (current !== sequence.current) return;
          setRequests((prior) => [
            ...new Map([...prior, ...result.results].map((entry) => [entry.id, entry])).values(),
          ]);
          setMore(result.more && result.consumed > 0);
          position.current = page + result.consumed;
        } else {
          const result = await call<TitlePage>('seerr_browse', {
            feed,
            query,
            page,
            filters: activeFilters,
          });
          if (current !== sequence.current) return;
          setTitles((prior) => [
            ...new Map([...prior, ...result.results].map((entry) => [focusId(entry), entry])).values(),
          ]);
          setMore(result.totalPages > page);
          position.current = page + 1;
        }
      } catch (reason) {
        if (current === sequence.current) setError(message(reason));
      } finally {
        if (current === sequence.current) {
          loading.current = false;
          setBusy(false);
        }
      }
    },
    [feed, query, activeFilters],
  );

  useEffect(() => {
    if (connection && !configuring) void load();
    return () => {
      sequence.current++;
    };
  }, [connection, configuring, load, refresh]);

  useEffect(() => {
    const end = pageEnd.current;
    if (!end || !more || busy || error || configuring || selected) return;

    let watching = true;
    const observer = new IntersectionObserver(
      ([entry]) => {
        if (!watching || !entry?.isIntersecting || !end.getClientRects().length) return;
        watching = false;
        observer.disconnect();
        void load(true);
      },
      { root: end.closest('.content'), rootMargin: '0px 0px 320px' },
    );
    observer.observe(end);
    return () => {
      watching = false;
      observer.disconnect();
    };
  }, [busy, configuring, error, load, more, requests, selected, titles]);

  useEffect(() => {
    if (selected || !restore.current) return;
    if (focusTarget(restore.current, false) || (!busy && focusTarget())) restore.current = undefined;
  }, [selected, busy, titles, requests]);

  function top() {
    root.current?.closest('.content')?.scrollTo(0, 0);
  }
  function open(title: Title, from = focusId(title)) {
    if (selected) detailHistory.current.push(selected);
    setSelected({ title, from });
    top();
  }
  function close(sent: boolean) {
    restore.current = selected?.from;
    if (sent) setRefresh((value) => value + 1);
    const previous = detailHistory.current.pop();
    setSelected(previous);
    if (previous) top();
  }
  function search() {
    if (feed === 'requests') setFeed('trending');
    if (query === draft.trim()) setRefresh((value) => value + 1);
    setQuery(draft.trim());
    setKeyboard(false);
  }
  function changeFeed(next: Feed) {
    if (next === feed && !query) return;
    setFeed(next);
    setDraft('');
    setQuery('');
    setKeyboard(false);
  }

  const hasContent = feed === 'requests' ? requests.length > 0 : titles.length > 0;
  return (
    <section
      ref={root}
      className="seerr"
      aria-label="Seerr Discover"
      onKeyDown={(event) => {
        if (!isBackKey(event.key) || event.defaultPrevented) return;
        if (keyboard) {
          setKeyboard(false);
          focusTarget('seerr-keyboard');
        } else if (configuring) {
          setConfiguring(false);
          requestAnimationFrame(() => focusTarget('seerr-connection'));
        } else return;
        event.preventDefault();
        event.stopPropagation();
      }}
    >
      {opening ? (
        <StateMessage title="Opening Discover…" />
      ) : connectionError ? (
        <StateMessage
          title="Couldn’t open Discover"
          body={connectionError}
          action={
            <button className="pill secondary" data-initial onClick={readConnection}>
              Retry
            </button>
          }
        />
      ) : !connection || configuring ? (
        <SeerrSetup
          key={connection?.address ?? 'new'}
          connection={connection ?? undefined}
          username={username}
          close={
            connection
              ? () => {
                  setConfiguring(false);
                  requestAnimationFrame(() => focusTarget('seerr-connection'));
                }
              : undefined
          }
          saved={(next) => {
            setConnection(next);
            setConfiguring(false);
            setFeed('trending');
            setDraft('');
            setQuery('');
            requestAnimationFrame(() => focusTarget());
          }}
        />
      ) : (
        <>
          {selected && (
            <SeerrDetails
              key={focusId(selected.title)}
              open={open}
              title={selected.title}
              connection={connection}
              close={close}
              showRequests={() => {
                detailHistory.current = [];
                setSelected(undefined);
                setRefresh((value) => value + 1);
                changeFeed('requests');
                requestAnimationFrame(() => focusTarget('seerr-tab-requests'));
              }}
            />
          )}
          <div className="page seerr-page" hidden={!!selected}>
            <header className="seerr-mag-header">
              <div className="seerr-mag-brand">
                <h1>Discover</h1>
                <button
                  className="seerr-conn-pill"
                  data-focus-id="seerr-connection"
                  onClick={() => {
                    setConfiguring(true);
                    top();
                  }}
                >
                  <span className="seerr-conn-dot" aria-hidden="true" />
                  Seerr
                </button>
              </div>
              <div className="seerr-mag-toolbar">
                <nav className="choice-list seerr-tabs" aria-label="Discover collections" data-focus-row>
                  {feeds.map(({ key, label }) => (
                    <button
                      key={key}
                      className="choice"
                      aria-pressed={feed === key && !query}
                      data-initial={key === 'trending' ? true : undefined}
                      data-focus-id={'seerr-tab-' + key}
                      onClick={() => changeFeed(key)}
                    >
                      {label}
                    </button>
                  ))}
                </nav>
                <form
                  className="seerr-search"
                  aria-label="Search Seerr"
                  onSubmit={(event) => {
                    event.preventDefault();
                    search();
                  }}
                >
                  <input
                    aria-label="Search movies and shows"
                    placeholder="Search Seerr…"
                    value={draft}
                    data-remote-text
                    data-focus-id="seerr-search"
                    onChange={(event) => setDraft(event.target.value)}
                  />
                  <button className="icon-button" type="submit" aria-label="Search Seerr">
                    <Search />
                  </button>
                  {draft && (
                    <button
                      type="button"
                      className="icon-button"
                      aria-label="Clear search"
                      onClick={() => {
                        setDraft('');
                        setQuery('');
                        focusTarget('seerr-search');
                      }}
                    >
                      <X />
                    </button>
                  )}
                  <button
                    type="button"
                    className="icon-button"
                    aria-label="On-screen keyboard"
                    aria-expanded={keyboard}
                    data-focus-id="seerr-keyboard"
                    onClick={() => {
                      setKeyboard(!keyboard);
                      if (!keyboard) requestAnimationFrame(() => focusTarget('keyboard-start'));
                    }}
                  >
                    <KeyboardIcon />
                  </button>
                </form>
              </div>
            </header>
            {filterOpen && (feed === 'movie' || feed === 'tv') && (
              <SeerrFilters
                kind={feed}
                value={filters[feed]}
                close={() => {
                  setFilterOpen(false);
                  requestAnimationFrame(() => focusTarget('seerr-filters'));
                }}
                apply={(value) => {
                  setFilters((old) => ({ ...old, [feed]: value }));
                  setFilterOpen(false);
                  top();
                  requestAnimationFrame(() => focusTarget('seerr-filters'));
                }}
              />
            )}
            {keyboard && (
              <Keyboard
                query={draft}
                setQuery={setDraft}
                close={() => {
                  search();
                  requestAnimationFrame(() => focusTarget('seerr-search'));
                }}
              />
            )}
            {query && <h2 className="seerr-results">Results for “{query}”</h2>}
            {feed === 'requests' ? (
              <div className="seerr-requests">
                {requests.map((request) => {
                  const title = request.titleInfo ?? {
                    id: request.media?.tmdbId,
                    mediaType: request.type || request.media?.mediaType,
                    mediaInfo: { status: request.media?.status },
                  };
                  return (
                    <button
                      className="seerr-request-row"
                      key={request.id}
                      data-focus-id={'seerr-request-' + request.id}
                      disabled={!title.id}
                      onClick={() => open(title, 'seerr-request-' + request.id)}
                    >
                      <Artwork src={art(title.posterPath)} />
                      <span className="seerr-request-name">
                        <strong>{nameOf(title)}</strong>
                        <span>
                          {request.seasons?.length
                            ? request.seasons.map((season) => seasonLabel(season.seasonNumber)).join(', ')
                            : titleMeta(title)}
                        </span>
                      </span>
                      <Status
                        status={requestStatus[request.status] ?? requestStatus[0]}
                        good={[2, 5].includes(request.status)}
                      />
                      <ArrowRight />
                    </button>
                  );
                })}
              </div>
            ) : (() => {
              const showMagazineLead = !query && titles.length >= 4;
              const lead = showMagazineLead ? titles[0] : undefined;
              const rising = showMagazineLead ? titles.slice(1, 4) : [];
              const gridTitles = showMagazineLead ? titles.slice(4) : titles;
              const activeGenre = (feed === 'movie' || feed === 'tv') ? (filters[feed].genre || '') : '';
              return (
                <>
                  {lead && (
                    <div className="seerr-mag-lead">
                      <button
                        type="button"
                        className="seerr-mag-feature"
                        data-focus-id={focusId(lead)}
                        style={
                          (art(lead.backdropPath, 'w1280') || art(lead.posterPath, 'w780'))
                            ? ({
                                '--mag-backdrop': `url("${(art(lead.backdropPath, 'w1280') || art(lead.posterPath, 'w780'))!.replaceAll('"', '%22')}")`,
                              } as CSSProperties)
                            : undefined
                        }
                        onClick={() => open(lead)}
                      >
                        <div className="seerr-mag-feature-bg" aria-hidden="true" />
                        <div className="seerr-mag-feature-copy">
                          <div className="seerr-mag-meta">
                            {titleRating(lead) && (
                              <span className="seerr-mag-rating">
                                <Star fill="currentColor" aria-hidden="true" />
                                {titleRating(lead)}
                              </span>
                            )}
                            {titleYear(lead) && <span>{titleYear(lead)}</span>}
                            <span>{lead.mediaType === 'tv' ? 'TV show' : 'Movie'}</span>
                            <Status
                              status={mediaStatus[lead.mediaInfo?.status ?? 0]}
                              good={lead.mediaInfo?.status === 5}
                            />
                          </div>
                          <h2>{nameOf(lead)}</h2>
                          {lead.overview && <p>{lead.overview}</p>}
                          <div className="seerr-mag-cta">
                            <span className="pill primary">
                              {lead.mediaInfo?.status === 5 ? 'View details' : 'Request or details'}
                              <ArrowRight />
                            </span>
                          </div>
                        </div>
                      </button>
                      <div className="seerr-mag-rising">
                        {rising.map((item) => {
                          const st = mediaStatus[item.mediaInfo?.status ?? 0];
                          const rating = titleRating(item);
                          return (
                            <button
                              type="button"
                              key={focusId(item)}
                              className="seerr-mag-row"
                              data-focus-id={focusId(item)}
                              onClick={() => open(item)}
                            >
                              <Artwork src={art(item.posterPath, 'w342')} className="seerr-mag-thumb" />
                              <span className="seerr-mag-row-copy">
                                <strong>{nameOf(item)}</strong>
                                <small>
                                  {[
                                    titleYear(item),
                                    item.mediaType === 'tv' ? 'TV show' : 'Movie',
                                    rating ? `★ ${rating}` : '',
                                  ]
                                    .filter(Boolean)
                                    .join(' · ')}
                                </small>
                              </span>
                              {st ? (
                                <Status status={st} good={item.mediaInfo?.status === 5} />
                              ) : (
                                <span className="seerr-mag-row-action">
                                  <ArrowRight />
                                </span>
                              )}
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}
                  {!query && (feed === 'movie' || feed === 'tv') && (
                    <div className="seerr-mag-ribbon" data-focus-row>
                      {quickGenres[feed].map((g) => (
                        <button
                          key={g.id || 'all'}
                          type="button"
                          className="seerr-genre-chip"
                          aria-pressed={activeGenre === g.id}
                          onClick={() =>
                            setFilters((old) => {
                              const next = { ...old[feed] };
                              if (g.id) next.genre = g.id;
                              else delete next.genre;
                              return { ...old, [feed]: next };
                            })
                          }
                        >
                          {g.label}
                        </button>
                      ))}
                      <button
                        type="button"
                        className="seerr-genre-chip seerr-filter-trigger"
                        data-focus-id="seerr-filters"
                        aria-pressed={filterCount(filters[feed]) > 0}
                        onClick={() => setFilterOpen(true)}
                      >
                        <SlidersHorizontal />
                        Filters{filterCount(filters[feed]) ? ` · ${filterCount(filters[feed])}` : ''}
                      </button>
                      {filterCount(filters[feed]) > 0 && (
                        <button
                          type="button"
                          className="seerr-genre-chip seerr-filter-clear"
                          onClick={() => setFilters((old) => ({ ...old, [feed]: {} }))}
                        >
                          Clear
                        </button>
                      )}
                    </div>
                  )}
                  <div className="tiles seerr-tiles">
                    {gridTitles.map((title) => {
                      const rating = titleRating(title);
                      return (
                        <button
                          className="seerr-tile"
                          key={focusId(title)}
                          data-focus-id={focusId(title)}
                          onClick={() => open(title)}
                        >
                          <div className="seerr-poster">
                            <Artwork src={art(title.posterPath)} />
                            {rating && <span className="seerr-rating-badge">★ {rating}</span>}
                            <Status
                              status={mediaStatus[title.mediaInfo?.status ?? 0]}
                              good={title.mediaInfo?.status === 5}
                            />
                          </div>
                          <strong>{nameOf(title)}</strong>
                          <span>{titleMeta(title)}</span>
                        </button>
                      );
                    })}
                  </div>
                </>
              );
            })()}
            {error ? (
              <StateMessage
                title="Couldn’t load from Seerr"
                body={error}
                action={
                  <button className="pill secondary" onClick={() => void load(more)}>
                    Retry
                  </button>
                }
              />
            ) : busy ? (
              <p className="seerr-hint" role="status">
                Loading from Seerr…
              </p>
            ) : !hasContent && !more ? (
              <StateMessage
                title={feed === 'requests' ? 'No requests yet' : 'No titles found'}
                action={
                  query ? (
                    <button className="pill secondary" onClick={search}>
                      Search again
                    </button>
                  ) : undefined
                }
                body={
                  feed === 'requests'
                    ? 'New requests and their approval status will appear here.'
                    : undefined
                }
              />
            ) : null}
            {more && <div ref={pageEnd} className="seerr-page-end" aria-hidden="true" />}
          </div>
        </>
      )}
    </section>
  );
}

function Status({ status, good = false }: { status?: string; good?: boolean }) {
  return status ? <span className={good ? 'seerr-status is-good' : 'seerr-status'}>{status}</span> : null;
}

function SeerrSetup({
  connection,
  username,
  close,
  saved,
}: {
  connection?: Connection;
  username: string;
  close?: () => void;
  saved: (connection: Connection | null) => void;
}) {
  const [editing, setEditing] = useState(!connection);
  const [address, setAddress] = useState(connection?.address || 'http://localhost:5055');
  const [followJellyfin, setFollowJellyfin] = useState(connection?.followJellyfin ?? false);
  const [port, setPort] = useState(String(connection?.port ?? 5055));
  const validPort = /^\d+$/.test(port) && Number(port) > 0 && Number(port) <= 65535;
  const [local, setLocal] = useState(false);
  const [account, setAccount] = useState(username);
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    focusTarget(editing ? 'seerr-address-mode' : 'seerr-reconnect');
  }, [editing]);

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || (followJellyfin ? !validPort : !address.trim()) || !account.trim()) return;
    setBusy(true);
    setError('');
    try {
      saved(
        await call<Connection>('seerr_connect', {
          address,
          account,
          password,
          local,
          followJellyfin,
          port: Number(port),
        }),
      );
    } catch (reason) {
      setError(message(reason));
      setBusy(false);
      requestAnimationFrame(() => focusTarget('seerr-password'));
    } finally {
      setPassword('');
    }
  }

  async function saveAddress() {
    if (busy || (followJellyfin && !validPort)) return;
    setBusy(true);
    setError('');
    try {
      saved(
        await call<Connection>('seerr_configure', { address, followJellyfin, port: Number(port) || 5055 }),
      );
    } catch (reason) {
      setError(message(reason));
      setBusy(false);
    }
  }

  async function disconnect() {
    setBusy(true);
    try {
      await call('seerr_disconnect');
      saved(null);
    } catch (reason) {
      setError(message(reason));
      setBusy(false);
    }
  }

  return (
    <div className="page seerr-setup">
      {close && (
        <button className="pill quiet" disabled={busy} onClick={close}>
          <ArrowLeft /> Back
        </button>
      )}
      <div className="seerr-setup-card">
        <Compass className="seerr-setup-mark" aria-hidden="true" />
        <h1>{editing ? 'Connect to Seerr' : 'Seerr connection'}</h1>
        <div className="seerr-form">
          <button
            type="button"
            className="seerr-address-mode"
            role="switch"
            aria-checked={followJellyfin}
            data-focus-id="seerr-address-mode"
            disabled={busy}
            onClick={() => setFollowJellyfin(!followJellyfin)}
          >
            <span>Use Jellyfin server addresses</span>
            <span className="seerr-switch" aria-hidden="true">
              <span />
            </span>
          </button>
          <p className="seerr-hint">Uses Jellyfin’s current host and scheme, with Seerr at its own port.</p>
          {followJellyfin ? (
            <label>
              Seerr port
              <input
                aria-label="Seerr port"
                inputMode="numeric"
                value={port}
                disabled={busy}
                aria-invalid={!validPort}
                onChange={(event) => setPort(event.target.value)}
              />
            </label>
          ) : (
            !editing && (
              <label>
                Seerr address
                <input
                  aria-label="Seerr address"
                  value={address}
                  disabled={busy}
                  onChange={(event) => setAddress(event.target.value)}
                />
              </label>
            )
          )}
        </div>
        {editing ? (
          <>
            <p>Find movies and shows and request them for your Jellyfin library.</p>
            <form className="seerr-form" onSubmit={(event) => void signIn(event)}>
              {!followJellyfin && (
                <label>
                  Seerr address
                  <input
                    data-initial
                    data-focus-id="seerr-address"
                    data-remote-text
                    required
                    value={address}
                    onChange={(event) => setAddress(event.target.value)}
                    disabled={busy}
                    autoComplete="url"
                  />
                </label>
              )}
              <div className="choice-list" data-focus-row>
                <button
                  type="button"
                  className="choice"
                  aria-pressed={!local}
                  disabled={busy}
                  onClick={() => {
                    setLocal(false);
                    setAccount(username);
                  }}
                >
                  Jellyfin account
                </button>
                <button
                  type="button"
                  className="choice"
                  aria-pressed={local}
                  disabled={busy}
                  onClick={() => {
                    setLocal(true);
                    setAccount('');
                  }}
                >
                  Seerr account
                </button>
              </div>
              <label>
                {local ? 'Seerr email address' : 'Jellyfin username'}
                <input
                  data-remote-text
                  required
                  value={account}
                  type={local ? 'email' : 'text'}
                  onChange={(event) => setAccount(event.target.value)}
                  disabled={busy}
                  autoComplete="username"
                />
              </label>
              <label>
                Password
                <input
                  data-focus-id="seerr-password"
                  data-remote-text
                  required={local}
                  value={password}
                  type="password"
                  onChange={(event) => setPassword(event.target.value)}
                  disabled={busy}
                  autoComplete="current-password"
                />
              </label>
              <button className="pill primary" disabled={busy || (followJellyfin && !validPort)}>
                {busy ? 'Signing in…' : 'Sign in'} <ArrowRight />
              </button>
            </form>
          </>
        ) : (
          <>
            <p>
              <strong>{connection?.name}</strong>
              <br />
              {connection?.address}
            </p>
            <button
              className="pill primary"
              disabled={busy || (followJellyfin && !validPort)}
              onClick={() => void saveAddress()}
            >
              Save connection <Check />
            </button>
            <div className="seerr-actions" data-focus-row>
              <button
                className="pill primary"
                data-initial
                data-focus-id="seerr-reconnect"
                disabled={busy}
                onClick={() => setEditing(true)}
              >
                Sign in again
              </button>
              <button className="pill secondary" disabled={busy} onClick={() => void disconnect()}>
                Disconnect
              </button>
            </div>
          </>
        )}
        {error && (
          <p className="seerr-error" role="alert">
            {error}
          </p>
        )}
      </div>
    </div>
  );
}

export function SeerrDetails({
  open,
  title,
  connection,
  close,
  showRequests,
  backLabel = 'Back to Discover',
}: {
  title: Title;
  open: (title: Title) => void;
  connection: Connection;
  close: (submitted: boolean) => void;
  showRequests: () => void;
  backLabel?: string;
}) {
  const [details, setDetails] = useState(title);
  const [chosen, setChosen] = useState<number[]>([]);
  const [busy, setBusy] = useState(true);
  const [ready, setReady] = useState(false);
  const [error, setError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [confirm, setConfirm] = useState(false);
  const [receipt, setReceipt] = useState<number>();
  const seasons = seasonsOf(details, connection.specials);
  const series = title.mediaType === 'tv';
  const chooseSeasons = series && connection.partial;
  const status = details.mediaInfo?.status ?? 0;
  const eligible =
    status !== 5 &&
    status !== 6 &&
    (series ? seasons.some((season) => !activeSeason(season.status)) : !activeSeason(status));

  useEffect(() => {
    let live = true;
    setBusy(true);
    setError('');
    void call<Title>('seerr_title', { kind: title.mediaType, id: title.id })
      .then((data) => {
        if (!live) return;
        setDetails(data);
        setReady(true);
        setChosen(
          seasonsOf(data, connection.specials)
            .filter((season) => !activeSeason(season.status))
            .map((season) => season.seasonNumber),
        );
      })
      .catch((reason) => live && setError(message(reason)))
      .finally(() => live && setBusy(false));
    return () => {
      live = false;
    };
  }, [title, connection.specials, refresh]);

  useEffect(() => {
    focusTarget('seerr-detail-back');
  }, []);
  useEffect(() => {
    if (confirm) focusTarget('seerr-cancel');
  }, [confirm]);
  useEffect(() => {
    if (receipt !== undefined) focusTarget('seerr-view-requests');
  }, [receipt]);

  function cancel() {
    setConfirm(false);
    requestAnimationFrame(() => focusTarget('seerr-send'));
  }
  async function send(quality?: QualityChoice) {
    if (busy || !eligible || (chooseSeasons && !chosen.length)) return;
    setConfirm(false);
    setBusy(true);
    setError('');
    try {
      const result = await call<{ status: number }>('seerr_request', {
        kind: title.mediaType,
        id: title.id,
        seasons: [...chosen].sort((a, b) => a - b),
        quality,
      });
      setReceipt(result.status ?? 0);
    } catch (reason) {
      setError(message(reason));
      requestAnimationFrame(() => focusTarget('seerr-send'));
    } finally {
      setBusy(false);
    }
  }

  const action = !series
    ? 'Request movie'
    : chooseSeasons
      ? `Request ${chosen.length} ${chosen.length === 1 ? 'season' : 'seasons'}`
      : 'Request series';
  const artwork = [art(details.backdropPath, 'w1280'), art(details.posterPath)]
    .filter(Boolean)
    .map((url) => `url("${url}")`)
    .join(', ');
  return (
    <div
      className="seerr-detail"
      onKeyDown={(event) => {
        if (!isBackKey(event.key)) return;
        event.preventDefault();
        event.stopPropagation();
        if (confirm) cancel();
        else if (!busy || !ready) close(receipt !== undefined);
      }}
    >
      <div inert={confirm}>
        <section className="hero seerr-hero">
          {artwork && (
            <div
              className="hero-image"
              aria-hidden="true"
              style={{ '--backdrop': artwork } as CSSProperties}
            />
          )}
          <div className="hero-content">
            <button
              className="pill quiet"
              data-initial
              data-focus-id="seerr-detail-back"
              disabled={busy && ready}
              onClick={() => close(receipt !== undefined)}
            >
              <ArrowLeft /> {backLabel}
            </button>
            <p className="seerr-kind">{titleMeta(details)}</p>
            <FittedTitle text={nameOf(details)} />
            <DetailSummary title={details} />
            {details.overview && <p className="seerr-overview">{details.overview}</p>}
            <Status status={mediaStatus[status]} good={status === 5} />
          </div>
        </section>
        <div className="seerr-detail-actions">
          {error && (
            <p className="seerr-error" role="alert">
              {error}
            </p>
          )}
          {busy && !ready && (
            <p role="status" className="seerr-hint">
              Loading from Seerr…
            </p>
          )}
          {!ready && !busy && (
            <button className="pill secondary" onClick={() => setRefresh((value) => value + 1)}>
              Retry
            </button>
          )}
          {ready && chooseSeasons && seasons.length > 0 && (
            <div>
              <h2>Choose seasons</h2>
              <div className="choice-list seerr-season-list" aria-label="Seasons">
                {seasons.map((season) => {
                  const enabled = eligible && !activeSeason(season.status);
                  const pressed = chosen.includes(season.seasonNumber);
                  return (
                    <button
                      key={season.seasonNumber}
                      className="choice"
                      aria-pressed={pressed}
                      disabled={!enabled || busy || receipt !== undefined}
                      onClick={() =>
                        setChosen((list) =>
                          pressed
                            ? list.filter((number) => number !== season.seasonNumber)
                            : [...list, season.seasonNumber],
                        )
                      }
                    >
                      {!enabled ? null : pressed ? <Check /> : <span className="seerr-check" />}
                      {seasonLabel(season.seasonNumber)}
                      {season.status > 0 && (
                        <span className="seerr-muted">{mediaStatus[season.status]}</span>
                      )}
                    </button>
                  );
                })}
              </div>
            </div>
          )}
          {receipt !== undefined ? (
            <div className="seerr-receipt" role="status">
              <Check />
              <div>
                <strong>Request sent</strong>
                <p>{requestStatus[receipt] ?? requestStatus[0]}</p>
              </div>
              <button className="pill secondary" data-focus-id="seerr-view-requests" onClick={showRequests}>
                My requests <ArrowRight />
              </button>
            </div>
          ) : ready && eligible ? (
            <button
              className="pill primary"
              data-focus-id="seerr-send"
              disabled={busy || (chooseSeasons && !chosen.length)}
              onClick={() => setConfirm(true)}
            >
              {busy ? 'Sending request…' : action} <ArrowRight />
            </button>
          ) : (
            ready &&
            series &&
            !mediaStatus[status] && <p className="seerr-hint">No seasons available to request</p>
          )}
        </div>
        {ready && <SeerrMetadata title={details} open={open} />}
      </div>
      {confirm && (
        <SeerrConfirm
          title={details}
          selection={
            series
              ? chooseSeasons
                ? [...chosen]
                    .sort((a, b) => a - b)
                    .map(seasonLabel)
                    .join(', ')
                : 'All seasons'
              : undefined
          }
          cancel={cancel}
          send={(quality) => void send(quality)}
        />
      )}
    </div>
  );
}

export function SeerrConfirm({
  title,
  selection,
  cancel,
  send,
}: {
  title: Title;
  selection?: ReactNode;
  cancel: () => void;
  send: (quality?: QualityChoice) => void;
}) {
  const [quality, setQuality] = useState<Quality | null>();
  const [failed, setFailed] = useState(false);
  const [profile, setProfile] = useState<number | null>(null);
  const [profilesOpen, setProfilesOpen] = useState(false);
  useEffect(() => {
    let live = true;
    void call<Quality | null>('seerr_quality', {
      kind: title.mediaType,
      id: title.id,
      anime: title.keywords?.some(({ id }) => id === 210024) ?? false,
    })
      .then((options) => {
        if (live) setQuality(options);
      })
      .catch(() => {
        if (live) {
          setFailed(true);
          setQuality(null);
        }
      });
    return () => {
      live = false;
    };
  }, [title]);

  const fallback = quality?.profiles.find(({ id }) => id === quality.defaultProfileId);
  const profiles = quality
    ? [
        { id: null, name: fallback?.name ?? 'Seerr default' },
        ...quality.profiles.filter(({ id }) => id !== fallback?.id),
      ]
    : [];
  const selected = profiles.find(({ id }) => id === profile);
  useEffect(() => {
    focusTarget('seerr-cancel');
  }, []);
  useEffect(() => {
    if (profilesOpen) focusTarget(`seerr-quality-${profile ?? 'default'}`);
  }, [profilesOpen, profile]);

  function closeProfiles() {
    setProfilesOpen(false);
    focusTarget('seerr-quality-trigger', false);
  }

  return (
    <div className="seerr-modal">
      <section
        role="dialog"
        aria-modal="true"
        aria-labelledby="seerr-confirm"
        data-focus-scope="active"
        onKeyDown={(event) => {
          if (isBackKey(event.key)) {
            event.preventDefault();
            event.stopPropagation();
            if (profilesOpen) closeProfiles();
            else cancel();
            return;
          }
          if (event.key !== 'Tab') return;
          const buttons = [...event.currentTarget.querySelectorAll('button')].filter(
            (button) => !button.closest('[hidden]'),
          );
          const first = buttons[0];
          const last = buttons[buttons.length - 1];
          if (event.target !== (event.shiftKey ? first : last)) return;
          event.preventDefault();
          (event.shiftKey ? last : first).focus();
        }}
      >
        <h2 id="seerr-confirm">Request {nameOf(title)}?</h2>
        {selection && <p className="seerr-selection">{selection}</p>}
        <p>Seerr will add this to My requests. Your account’s approval rules apply.</p>
        {quality ? (
          <div className="seerr-quality">
            <span id="seerr-quality-label">Quality profile</span>
            <button
              type="button"
              className="seerr-quality-trigger"
              data-focus-id="seerr-quality-trigger"
              aria-labelledby="seerr-quality-label seerr-quality-selected"
              aria-expanded={profilesOpen}
              aria-controls="seerr-quality-options"
              onClick={() => (profilesOpen ? closeProfiles() : setProfilesOpen(true))}
            >
              <span id="seerr-quality-selected">{selected?.name}</span>
              {profile === null && fallback && <span className="seerr-quality-default">Default</span>}
              <ChevronDown aria-hidden="true" />
            </button>
            <div
              id="seerr-quality-options"
              className="seerr-quality-options"
              role="group"
              aria-labelledby="seerr-quality-label"
              hidden={!profilesOpen}
            >
              {profiles.map(({ id, name }) => (
                <button
                  type="button"
                  key={id ?? 'default'}
                  className="seerr-quality-option"
                  data-focus-id={`seerr-quality-${id ?? 'default'}`}
                  aria-pressed={id === profile}
                  onClick={() => {
                    setProfile(id);
                    closeProfiles();
                  }}
                >
                  <span>{name}</span>
                  {id === null && fallback && <span className="seerr-quality-default">Default</span>}
                  {id === profile && <Check aria-hidden="true" />}
                </button>
              ))}
            </div>
          </div>
        ) : quality === undefined ? (
          <p role="status">Loading quality profiles…</p>
        ) : (
          failed && <p role="status">Quality profiles are unavailable. Seerr will use its default.</p>
        )}
        <div className="seerr-actions" data-focus-row>
          <button className="pill secondary" data-focus-id="seerr-cancel" onClick={cancel}>
            Cancel
          </button>
          <button
            className="pill primary"
            onClick={() =>
              send(
                quality && profile !== null
                  ? { serverId: quality.serverId, profileId: profile }
                  : undefined,
              )
            }
          >
            Send request <ArrowRight />
          </button>
        </div>
      </section>
    </div>
  );
}
