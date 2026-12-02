import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ExternalLink, Play, X } from 'lucide-react';
import { call, message } from './model';
import { Artwork } from './Theater';
import type { Title } from './Seerr';
export type Person = { id: number; name: string; character?: string; job?: string; profilePath?: string };
type Episode = {
  id: number;
  name: string;
  airDate?: string;
  episodeNumber: number;
  overview?: string;
  stillPath?: string;
  voteAverage?: number;
};
export type RichMetadata = {
  tagline?: string;
  runtime?: number;
  episodeRunTime?: number[];
  genres?: { id: number; name: string }[];
  voteAverage?: number;
  voteCount?: number;
  status?: string;
  budget?: number;
  revenue?: number;
  originalTitle?: string;
  originalName?: string;
  originalLanguage?: string;
  spokenLanguages?: { englishName?: string; name: string }[];
  productionCompanies?: { name: string }[];
  productionCountries?: { name: string }[];
  networks?: { name: string }[];
  createdBy?: Person[];
  numberOfSeasons?: number;
  numberOfEpisodes?: number;
  lastAirDate?: string;
  releases?: { results: { iso_3166_1: string; release_dates?: { certification?: string }[] }[] };
  contentRatings?: { results: { iso_3166_1: string; rating: string }[] };
  credits?: { cast?: Person[]; crew?: Person[] };
  relatedVideos?: { key: string; site: string; name: string; type: string }[];
  homepage?: string;
  imdbId?: string;
  externalIds?: { imdbId?: string; tvdbId?: number };
  collection?: { id: number; name: string };
  watchProviders?: {
    iso_3166_1: string;
    link: string;
    flatrate?: { id: number; name: string }[];
    buy?: { id: number; name: string }[];
    rent?: { id: number; name: string }[];
  }[];
};
const image = (path?: string, size = 'w500') =>
  path && /^\/[\w-]+\.(jpg|png|webp)$/.test(path) ? `https://image.tmdb.org/t/p/${size}${path}` : undefined;
const names = (list?: { name: string }[]) => list?.map((v) => v.name).join(', ');
const label = (t: Title) => t.title || t.name || 'Untitled';
export const displayName = (code: string, type: 'region' | 'language') => {
  try {
    return new Intl.DisplayNames(['en'], { type }).of(code) || code;
  } catch {
    return code;
  }
};
const money = (value?: number) =>
  value && value > 0
    ? new Intl.NumberFormat('en', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 }).format(
        value,
      )
    : '';
export function DetailSummary({ title }: { title: Title }) {
  const ratings =
    title.mediaType === 'tv'
      ? title.contentRatings?.results.map((v) => ({ country: v.iso_3166_1, rating: v.rating }))
      : title.releases?.results.flatMap((v) =>
          (v.release_dates || []).map((r) => ({ country: v.iso_3166_1, rating: r.certification })),
        );
  const certification =
    ratings?.find((v) => v.country === 'US' && v.rating) || ratings?.find((v) => v.rating);
  const runtime = title.runtime || title.episodeRunTime?.[0];
  const text = [
    certification?.rating,
    runtime ? `${runtime} min` : '',
    names(title.genres),
    title.numberOfSeasons
      ? `${title.numberOfSeasons} seasons · ${title.numberOfEpisodes || 0} episodes`
      : '',
  ].filter(Boolean);
  return (
    <>
      {text.length > 0 && <p className="seerr-detail-meta">{text.join(' · ')}</p>}
      {title.tagline && <p className="seerr-tagline">{title.tagline}</p>}
    </>
  );
}
function useResource<T>(
  title: { mediaType: 'movie' | 'tv'; id: number },
  section: string,
  number?: number,
) {
  const [value, setValue] = useState<T>();
  const [error, setError] = useState('');
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let live = true;
    setValue(undefined);
    setError('');
    void call<T>('seerr_details', { kind: title.mediaType, id: title.id, section, number })
      .then((v) => live && setValue(v))
      .catch((e) => live && setError(message(e)));
    return () => {
      live = false;
    };
  }, [title.mediaType, title.id, section, number, version]);
  return { value, error, retry: () => setVersion((v) => v + 1) };
}
function Pending({ resource }: { resource: { value: unknown; error: string; retry: () => void } }) {
  return resource.error ? (
    <div className="seerr-supplement-error">
      <p>{resource.error}</p>
      <button className="pill secondary" onClick={resource.retry}>
        Retry this section
      </button>
    </div>
  ) : !resource.value ? (
    <p className="seerr-hint" role="status">
      Loading…
    </p>
  ) : null;
}
function Link({ url, children }: { url?: string; children: ReactNode }) {
  const [error, setError] = useState('');
  if (!url || !/^https?:\/\//.test(url)) return null;
  return (
    <span className="seerr-web-link">
      <button
        className="pill secondary"
        onClick={() => {
          setError('');
          void call('seerr_open_link', { url }).catch((e) => setError(message(e)));
        }}
      >
        {children}
        <ExternalLink size={18} />
      </button>
      {error && <span role="alert">{error}</span>}
    </span>
  );
}
function Tiles({ titles, open }: { titles: Title[]; open: (title: Title) => void }) {
  return (
    <>
      {titles.map((t) => (
        <button className="seerr-related-tile" key={`${t.mediaType}-${t.id}`} onClick={() => open(t)}>
          <Artwork src={image(t.posterPath)} />
          <strong>{label(t)}</strong>
          <span>
            {(t.releaseDate || t.firstAirDate)?.slice(0, 4)}
            {t.voteAverage ? ` · ${t.voteAverage.toFixed(1)}/10` : ''}
          </span>
        </button>
      ))}
    </>
  );
}
function Related({
  title,
  section,
  open,
}: {
  title: Title;
  section: 'recommendations' | 'similar';
  open: (title: Title) => void;
}) {
  const [titles, setTitles] = useState<Title[]>([]);
  const [page, setPage] = useState(1);
  const [more, setMore] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const end = useRef<HTMLDivElement>(null);
  const lock = useRef(false);
  const live = useRef(true);
  async function load() {
    if (lock.current || !more) return;
    lock.current = true;
    setBusy(true);
    setError('');
    try {
      const data = await call<{ results: Title[]; totalPages: number }>('seerr_details', {
        kind: title.mediaType,
        id: title.id,
        section,
        page,
      });
      if (!live.current) return;
      const incoming = data.results
        .filter((t) => !t.mediaType || ['movie', 'tv'].includes(t.mediaType))
        .map((t) => ({ ...t, mediaType: t.mediaType || title.mediaType }));
      setTitles((old) => [
        ...old,
        ...incoming.filter((t) => !old.some((v) => v.id === t.id && v.mediaType === t.mediaType)),
      ]);
      setPage(page + 1);
      setMore(page < data.totalPages);
    } catch (e) {
      if (live.current) setError(message(e));
    } finally {
      if (live.current) setBusy(false);
      lock.current = false;
    }
  }
  useEffect(() => {
    live.current = true;
    void load();
    return () => {
      live.current = false;
    };
  }, []);
  useEffect(() => {
    if (!end.current || !more || busy || error || !titles.length) return;
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) void load();
      },
      { rootMargin: '250px' },
    );
    observer.observe(end.current);
    return () => observer.disconnect();
  }, [titles, more, busy, error]);
  if (!busy && !error && !titles.length) return null;
  return (
    <section>
      <h2>{section === 'similar' ? 'More like this' : 'Recommendations'}</h2>
      <div className="seerr-horizontal" data-focus-row>
        <Tiles titles={titles} open={open} />
        <div ref={end} className="seerr-shelf-end" />
        {busy && <p role="status">Loading…</p>}
        {error && (
          <button className="pill secondary" onClick={() => void load()}>
            Retry
          </button>
        )}
      </div>
    </section>
  );
}
function Collection({ title, open }: { title: Title; open: (title: Title) => void }) {
  const resource = useResource<{ parts: Title[] }>({ ...title, id: title.collection!.id }, 'collection');
  return (
    <section>
      <h2>{title.collection!.name}</h2>
      <Pending resource={resource} />
      <div className="seerr-horizontal" data-focus-row>
        <Tiles
          titles={(resource.value?.parts || []).map((t) => ({ ...t, mediaType: 'movie' }))}
          open={open}
        />
      </div>
    </section>
  );
}
function Season({ title, number }: { title: Title; number: number }) {
  const r = useResource<{ overview?: string; episodes: Episode[] }>(title, 'season', number);
  return (
    <div className="seerr-episodes">
      <Pending resource={r} />
      {r.value?.overview && <p>{r.value.overview}</p>}
      {r.value?.episodes.map((e) => (
        <article key={e.id}>
          <Artwork src={image(e.stillPath)} />
          <div>
            <h3>
              {e.episodeNumber}. {e.name}
            </h3>
            <p className="seerr-muted">
              {[e.airDate, e.voteAverage ? `${e.voteAverage.toFixed(1)}/10` : '']
                .filter(Boolean)
                .join(' · ')}
            </p>
            <p>{e.overview}</p>
          </div>
        </article>
      ))}
    </div>
  );
}
function Ratings({ title }: { title: Title }) {
  const r = useResource<{
    rt?: { criticsScore?: number; audienceScore?: number };
    imdb?: { criticsScore?: number };
    criticsScore?: number;
    audienceScore?: number;
  }>(title, 'ratings');
  const rt = r.value?.rt || r.value;
  const ratings = [
    [
      'TMDB',
      title.voteCount && title.voteAverage
        ? `${title.voteAverage.toFixed(1)}/10 · ${title.voteCount.toLocaleString()} votes`
        : '',
    ],
    ['IMDb', r.value?.imdb?.criticsScore ? `${r.value.imdb.criticsScore}/10` : ''],
    ['Critics', rt?.criticsScore != null ? `${rt.criticsScore}%` : ''],
    ['Audience', rt?.audienceScore != null ? `${rt.audienceScore}%` : ''],
  ].filter((v) => v[1]);
  return (
    <section>
      <h2>Ratings</h2>
      {ratings.length ? (
        <dl className="seerr-facts">
          {ratings.map(([k, v]) => (
            <div key={k}>
              <dt>{k}</dt>
              <dd>{v}</dd>
            </div>
          ))}
        </dl>
      ) : r.value ? (
        <p>No ratings available yet.</p>
      ) : null}
      <Pending resource={r} />
    </section>
  );
}
function PersonDetails({
  person,
  title,
  close,
  open,
}: {
  person: Person;
  title: Title;
  close: () => void;
  open: (title: Title) => void;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const info = useResource<{
    biography?: string;
    birthday?: string;
    deathday?: string;
    placeOfBirth?: string;
    knownForDepartment?: string;
    alsoKnownAs?: string[];
  }>({ ...title, id: person.id }, 'person');
  const credits = useResource<{ cast: Title[]; crew: Title[] }>({ ...title, id: person.id }, 'credits');
  useEffect(() => {
    ref.current?.focus();
    ref.current?.scrollIntoView({ block: 'start' });
  }, []);
  const films = [...(credits.value?.cast || []), ...(credits.value?.crew || [])]
    .filter(
      (t, i, a) =>
        ['movie', 'tv'].includes(t.mediaType) &&
        a.findIndex((v) => v.id === t.id && v.mediaType === t.mediaType) === i,
    )
    .sort((a, b) => (b.voteCount || 0) - (a.voteCount || 0));
  return (
    <section className="seerr-person-detail" ref={ref} tabIndex={-1}>
      <header>
        <h2>{person.name}</h2>
        <button className="pill secondary" onClick={close}>
          <X />
          Close person
        </button>
      </header>
      <div className="seerr-person-bio">
        <Artwork src={image(person.profilePath)} />
        <div>
          <p>
            {[
              info.value?.knownForDepartment,
              info.value?.birthday && `Born ${info.value.birthday}`,
              info.value?.placeOfBirth,
              info.value?.deathday && `Died ${info.value.deathday}`,
            ]
              .filter(Boolean)
              .join(' · ')}
          </p>
          <p className="seerr-biography">
            {info.value?.biography || (info.value ? 'No biography available.' : '')}
          </p>
          {info.value?.alsoKnownAs?.length ? (
            <p>Also known as: {info.value.alsoKnownAs.join(', ')}</p>
          ) : null}
          <Pending resource={info} />
        </div>
      </div>
      <h3>Filmography</h3>
      <Pending resource={credits} />
      <div className="seerr-horizontal" data-focus-row>
        <Tiles titles={films} open={open} />
      </div>
    </section>
  );
}
export function SeerrMetadata({ title, open }: { title: Title; open: (title: Title) => void }) {
  const [person, setPerson] = useState<Person>();
  const [crewOpen, setCrewOpen] = useState(false);
  const [season, setSeason] = useState<number>();
  const [country, setCountry] = useState(() =>
    title.watchProviders?.some((v) => v.iso_3166_1 === 'IN')
      ? 'IN'
      : title.watchProviders?.some((v) => v.iso_3166_1 === 'US')
        ? 'US'
        : title.watchProviders?.[0]?.iso_3166_1 || 'US',
  );
  const facts = [
    ['Status', title.status],
    ['Release date', title.releaseDate || title.firstAirDate],
    ['Last aired', title.lastAirDate],
    ['Original title', title.originalTitle || title.originalName],
    [
      'Original language',
      title.originalLanguage ? displayName(title.originalLanguage, 'language') : '',
    ],
    ['Languages', title.spokenLanguages?.map((v) => v.englishName || v.name).join(', ')],
    ['Countries', names(title.productionCountries)],
    ['Studios', names(title.productionCompanies)],
    ['Networks', names(title.networks)],
    ['Budget', money(title.budget)],
    ['Revenue', money(title.revenue)],
  ].filter((v) => v[1]);
  const cast = title.credits?.cast || [];
  const crew = [
    ...(title.createdBy || []).map((v) => ({ ...v, job: 'Creator' })),
    ...(title.credits?.crew || []),
  ];
  const leads = crew
    .filter((v) =>
      [
        'Director',
        'Creator',
        'Screenplay',
        'Writer',
        'Producer',
        'Original Music Composer',
        'Director of Photography',
      ].includes(v.job || ''),
    )
    .slice(0, 12);
  const videos = [...(title.relatedVideos || [])]
    .filter((v) => v.site === 'YouTube' && /^[\w-]{6,20}$/.test(v.key))
    .sort((a, b) => (a.type === 'Trailer' ? -1 : 0) - (b.type === 'Trailer' ? -1 : 0));
  const provider = title.watchProviders?.find((v) => v.iso_3166_1 === country);
  const ext = title.externalIds;
  const crewList = (people: Person[]) => (
    <div className="seerr-crew">
      {people.map((p, i) => (
        <button className="seerr-credit" key={`${p.id}-${i}`} onClick={() => setPerson(p)}>
          <strong>{p.name}</strong>
          <span>{p.job}</span>
        </button>
      ))}
    </div>
  );
  return (
    <div className="seerr-metadata">
      <main>
        {leads.length > 0 && (
          <section>
            <h2>Behind the story</h2>
            {crewList(leads)}
          </section>
        )}
        {cast.length > 0 && (
          <section>
            <h2>
              Cast <span className="seerr-muted">{cast.length}</span>
            </h2>
            <div className="seerr-horizontal" data-focus-row>
              {cast.map((p, i) => (
                <button className="seerr-cast" key={`${p.id}-${i}`} onClick={() => setPerson(p)}>
                  <Artwork src={image(p.profilePath, 'w185')} />
                  <strong>{p.name}</strong>
                  <span>{p.character}</span>
                </button>
              ))}
            </div>
          </section>
        )}
        {person && (
          <PersonDetails
            key={person.id}
            person={person}
            title={title}
            close={() => setPerson(undefined)}
            open={open}
          />
        )}
        {crew.length > 0 && (
          <div className="seerr-expand">
            <button
              type="button"
              className="seerr-expand-trigger"
              aria-expanded={crewOpen}
              onClick={() => setCrewOpen((v) => !v)}
            >
              <span aria-hidden="true">{crewOpen ? '▼' : '▶'}</span>
              Full crew · {crew.length} credits
            </button>
            {crewOpen && crewList(crew)}
          </div>
        )}
        {!!title.keywords?.length && (
          <section>
            <h2>Themes</h2>
            <div className="seerr-tags">
              {title.keywords.map((k) => (
                <span key={k.id}>{k.name}</span>
              ))}
            </div>
          </section>
        )}
        {!!title.seasons?.length && (
          <section>
            <h2>Seasons & episodes</h2>
            <div className="seerr-tags">
              {title.seasons.map((s) => (
                <button
                  className="pill secondary"
                  aria-pressed={season === s.seasonNumber}
                  key={s.seasonNumber}
                  onClick={() => setSeason(season === s.seasonNumber ? undefined : s.seasonNumber)}
                >
                  {s.seasonNumber === 0 ? 'Specials' : `Season ${s.seasonNumber}`} · {s.episodeCount || 0}{' '}
                  episodes
                </button>
              ))}
            </div>
            {season !== undefined && <Season key={season} title={title} number={season} />}
          </section>
        )}
        {!!videos.length && (
          <section>
            <h2>Trailers & extras</h2>
            <div className="seerr-horizontal" data-focus-row>
              {videos.map((v) => (
                <div className="seerr-video" key={v.key}>
                  <Artwork src={`https://i.ytimg.com/vi/${v.key}/hqdefault.jpg`} />
                  <Link url={`https://www.youtube.com/watch?v=${v.key}`}>
                    <Play />
                    {v.name}
                  </Link>
                  <span>{v.type}</span>
                </div>
              ))}
            </div>
          </section>
        )}
        {title.collection && <Collection title={title} open={open} />}
        <Related title={title} section="recommendations" open={open} />
        <Related title={title} section="similar" open={open} />
      </main>
      <aside>
        <section>
          <h2>About this title</h2>
          {title.posterPath && <Artwork className="seerr-detail-poster" src={image(title.posterPath)} />}
          <dl className="seerr-facts">
            {facts.map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{v}</dd>
              </div>
            ))}
          </dl>
        </section>
        <Ratings title={title} />
        {!!title.watchProviders?.length && (
          <section>
            <h2>Where to watch</h2>
            <p className="seerr-muted">Availability by country · JustWatch / TMDB</p>
            <div className="seerr-regions" aria-label="Availability country">
              {title.watchProviders.map((p) => (
                <button
                  className="choice"
                  key={p.iso_3166_1}
                  aria-pressed={country === p.iso_3166_1}
                  onClick={() => setCountry(p.iso_3166_1)}
                >
                  {displayName(p.iso_3166_1, 'region')}
                </button>
              ))}
            </div>
            {(['flatrate', 'rent', 'buy'] as const).map((k) =>
              provider?.[k]?.length ? (
                <p key={k}>
                  <strong>{k === 'flatrate' ? 'Stream' : k === 'rent' ? 'Rent' : 'Buy'}</strong>
                  <br />
                  {names(provider[k])}
                </p>
              ) : null,
            )}
            <Link url={provider?.link}>View providers</Link>
          </section>
        )}
        <section>
          <h2>Explore elsewhere</h2>
          <div className="seerr-links">
            <Link url={`https://www.themoviedb.org/${title.mediaType}/${title.id}`}>TMDB</Link>
            <Link
              url={
                ext?.imdbId || title.imdbId
                  ? `https://www.imdb.com/title/${ext?.imdbId || title.imdbId}/`
                  : undefined
              }
            >
              IMDb
            </Link>
            <Link url={ext?.tvdbId ? `https://thetvdb.com/?tab=series&id=${ext.tvdbId}` : undefined}>
              TVDB
            </Link>
            <Link url={title.homepage}>Official website</Link>
          </div>
        </section>
      </aside>
    </div>
  );
}
