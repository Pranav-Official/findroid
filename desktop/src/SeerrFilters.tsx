import { useEffect, useState } from 'react';
import { Keyboard as KeyboardIcon, SlidersHorizontal, X } from 'lucide-react';
import { call, message } from './model';
import { focusTarget, isBackKey } from './focus';
import { Keyboard } from './Theater';
import { displayName } from './SeerrMetadata';
export type Filters = Record<string, string>;
type Option = { id: string; name: string; logo?: string };
const known = new Map<string, string>();
export const filterCount = (filters: Filters) =>
  Object.entries(filters).filter(
    ([k, v]) => v && !['watchRegion', 'certificationCountry', 'sortBy'].includes(k),
  ).length;
const statuses = ['Returning Series', 'Planned', 'In Production', 'Ended', 'Canceled', 'Pilot'].map(
  (name, id) => ({ id: String(id), name }),
);
export function SeerrFilters({
  kind,
  value,
  apply,
  close,
}: {
  kind: 'movie' | 'tv';
  value: Filters;
  apply: (value: Filters) => void;
  close: () => void;
}) {
  const [draft, setDraft] = useState<Filters>(value);
  const [tab, setTab] = useState('Story');
  const [error, setError] = useState('');
  const [keyboard, setKeyboard] = useState<{ value: string; change: (v: string) => void }>();
  const update = (key: string, value: string) =>
    setDraft((old) => {
      const next = { ...old };
      if (value) next[key] = value;
      else delete next[key];
      return next;
    });
  useEffect(() => {
    focusTarget('filter-start');
  }, []);
  useEffect(() => {
    if (keyboard) requestAnimationFrame(() => focusTarget('keyboard-start'));
  }, [!!keyboard]);
  const country = draft.watchRegion || 'US';
  const ratingCountry = draft.certificationCountry || 'US';
  function submit() {
    for (const prefix of ['withRuntime', 'voteAverage', 'voteCount']) {
      if (
        draft[prefix + 'Gte'] &&
        draft[prefix + 'Lte'] &&
        Number(draft[prefix + 'Gte']) > Number(draft[prefix + 'Lte'])
      ) {
        setError('Each minimum must be lower than its maximum.');
        return;
      }
    }
    const prefix = kind === 'movie' ? 'primaryReleaseDate' : 'firstAirDate';
    if (draft[prefix + 'Gte'] && draft[prefix + 'Lte'] && draft[prefix + 'Gte'] > draft[prefix + 'Lte']) {
      setError('The start date must come before the end date.');
      return;
    }
    for (const [key, limit] of [
      ['withRuntime', 400],
      ['voteAverage', 10],
      ['voteCount', 1000000],
    ] as const) {
      for (const suffix of ['Gte', 'Lte']) {
        const value = draft[key + suffix];
        if (value && (!Number.isFinite(Number(value)) || Number(value) < 0 || Number(value) > limit)) {
          setError('Choose values within the displayed range.');
          return;
        }
      }
    }
    for (const suffix of ['Gte', 'Lte']) {
      const date = draft[prefix + suffix];
      if (
        date &&
        (!/^\d{4}-\d{2}-\d{2}$/.test(date) ||
          Number.isNaN(Date.parse(date)) ||
          new Date(date).toISOString().slice(0, 10) !== date)
      ) {
        setError('Use a valid date in YYYY-MM-DD format.');
        return;
      }
    }
    apply({
      ...draft,
      ...(draft.certification && !draft.certificationCountry ? { certificationCountry: 'US' } : {}),
      ...(draft.watchProviders && !draft.watchRegion ? { watchRegion: 'US' } : {}),
    });
  }
  const range = (label: string, prefix: string, max: number, step = 1) => (
    <fieldset>
      <legend>{label}</legend>
      <div className="seerr-filter-pair">
        <TextField
          draft={draft}
          update={update}
          label="Minimum"
          field={prefix + 'Gte'}
          type="number"
          min={0}
          max={max}
          step={step}
        />
        <TextField
          draft={draft}
          update={update}
          label="Maximum"
          field={prefix + 'Lte'}
          type="number"
          min={0}
          max={max}
          step={step}
        />
      </div>
    </fieldset>
  );
  return (
    <div
      className="seerr-filter-overlay"
      onKeyDown={(e) => {
        if (e.key === 'Tab') {
          const scope = e.currentTarget.querySelector('[role="dialog"]')!;
          const elements = Array.from(scope.querySelectorAll<HTMLElement>('button,input,summary')).filter(
            (el) => el.getClientRects().length && !el.matches(':disabled'),
          );
          const edge = e.shiftKey ? elements[0] : elements.at(-1);
          if (document.activeElement === edge) {
            e.preventDefault();
            (e.shiftKey ? elements.at(-1) : elements[0])?.focus();
          }
        }
        if (isBackKey(e.key)) {
          e.preventDefault();
          e.stopPropagation();
          if (keyboard) setKeyboard(undefined);
          else close();
        }
      }}
    >
      <section
        className="seerr-filter-panel"
        role="dialog"
        aria-modal="true"
        aria-labelledby="seerr-filters-heading"
        data-focus-scope="active"
      >
        <header>
          <div>
            <h2 id="seerr-filters-heading">
              <SlidersHorizontal /> Find your next {kind === 'movie' ? 'movie' : 'series'}
            </h2>
            <p>{filterCount(draft)} active filters</p>
          </div>
          <button className="icon-button" aria-label="Close filters" onClick={close}>
            <X />
          </button>
        </header>
        <nav className="choice-list" aria-label="Filter groups">
          {['Story', 'Ratings & length', 'Availability'].map((t) => (
            <button
              className="choice"
              data-focus-id={t === 'Story' ? 'filter-start' : undefined}
              key={t}
              aria-pressed={tab === t}
              onClick={() => setTab(t)}
            >
              {t}
            </button>
          ))}
        </nav>
        <div className="seerr-filter-body">
          <div hidden={tab !== 'Story'}>
            <fieldset>
              <legend>Sort by</legend>
              <Choices
                options={[
                  { id: 'popularity.desc', name: 'Popular' },
                  { id: 'vote_average.desc', name: 'Highest rated' },
                  {
                    id: kind === 'movie' ? 'primary_release_date.desc' : 'first_air_date.desc',
                    name: 'Newest',
                  },
                  {
                    id: kind === 'movie' ? 'primary_release_date.asc' : 'first_air_date.asc',
                    name: 'Oldest',
                  },
                ]}
                selected={draft.sortBy || 'popularity.desc'}
                change={(v) => update('sortBy', v)}
              />
            </fieldset>
            <fieldset>
              <legend>{kind === 'movie' ? 'Release date' : 'First air date'}</legend>
              <div className="seerr-filter-pair">
                <TextField
                  draft={draft}
                  update={update}
                  label="From"
                  field={(kind === 'movie' ? 'primaryReleaseDate' : 'firstAirDate') + 'Gte'}
                  type="text"
                  placeholder="YYYY-MM-DD"
                />
                <TextField
                  draft={draft}
                  update={update}
                  label="To"
                  field={(kind === 'movie' ? 'primaryReleaseDate' : 'firstAirDate') + 'Lte'}
                  type="text"
                  placeholder="YYYY-MM-DD"
                />
              </div>
            </fieldset>
            <OptionField
              label="Genres"
              kind={kind}
              section="genres"
              selected={draft.genre || ''}
              change={(v) => update('genre', v)}
              multi
            />
            {kind === 'tv' && (
              <fieldset>
                <legend>Status</legend>
                <Choices
                  options={statuses}
                  selected={(draft.status || '').replaceAll('|', ',')}
                  change={(v) => update('status', v.replaceAll(',', '|'))}
                  multi
                />
              </fieldset>
            )}
            <OptionField
              label="Keywords"
              kind={kind}
              section="keywords"
              selected={draft.keywords || ''}
              change={(v) => update('keywords', v)}
              multi
              searchable
              keyboard={setKeyboard}
            />
            <OptionField
              label="Exclude keywords"
              kind={kind}
              section="keywords"
              selected={draft.excludeKeywords || ''}
              change={(v) => update('excludeKeywords', v)}
              multi
              searchable
              keyboard={setKeyboard}
            />
            <OptionField
              label="Original language"
              kind={kind}
              section="languages"
              selected={draft.language || ''}
              change={(v) => update('language', v)}
              keyboard={setKeyboard}
            />
            {kind === 'movie' && (
              <OptionField
                label="Studio"
                kind={kind}
                section="company"
                selected={draft.studio || ''}
                change={(v) => update('studio', v)}
                searchable
                keyboard={setKeyboard}
              />
            )}
          </div>
          <div hidden={tab !== 'Ratings & length'}>
            <OptionField
              label="Content rating country"
              kind={kind}
              section="regions"
              selected={ratingCountry}
              change={(v) => setDraft((old) => ({ ...old, certificationCountry: v, certification: '' }))}
              keyboard={setKeyboard}
            />
            <OptionField
              label="Content rating"
              kind={kind}
              section="certifications"
              multi
              region={ratingCountry}
              selected={draft.certification || ''}
              change={(v) => update('certification', v)}
            />
            {range('Runtime · minutes', 'withRuntime', 400)}
            {range('TMDB user score · 0–10', 'voteAverage', 10, 0.1)}
            {range('TMDB user vote count', 'voteCount', 1000000)}
          </div>
          <div hidden={tab !== 'Availability'}>
            <OptionField
              label="Streaming country"
              kind={kind}
              section="regions"
              selected={country}
              change={(v) => setDraft((old) => ({ ...old, watchRegion: v, watchProviders: '' }))}
              keyboard={setKeyboard}
            />
            <OptionField
              label="Streaming services"
              kind={kind}
              section="providers"
              region={country}
              selected={draft.watchProviders || ''}
              change={(v) => update('watchProviders', v)}
              multi
              keyboard={setKeyboard}
            />
          </div>
          {keyboard && (
            <Keyboard
              query={keyboard.value}
              setQuery={(v) => {
                keyboard.change(v);
                setKeyboard({ ...keyboard, value: v });
              }}
              close={() => setKeyboard(undefined)}
            />
          )}
        </div>
        {error && (
          <p className="seerr-error" role="alert">
            {error}
          </p>
        )}
        <footer>
          <button
            className="pill secondary"
            onClick={() => {
              setDraft({});
              setError('');
            }}
          >
            Reset all
          </button>
          <button className="pill primary" onClick={submit}>
            Show results
          </button>
        </footer>
      </section>
    </div>
  );
}
function Choices({
  options,
  selected,
  change,
  multi,
}: {
  options: Option[];
  selected: string;
  change: (value: string) => void;
  multi?: boolean;
}) {
  const parts = selected.split(',').filter(Boolean);
  return (
    <div className="seerr-filter-options">
      {options.map((o) => (
        <button
          type="button"
          className="choice"
          key={o.id}
          aria-pressed={parts.includes(o.id)}
          onClick={() => {
            change(
              multi
                ? (parts.includes(o.id) ? parts.filter((v) => v !== o.id) : [...parts, o.id]).join(',')
                : parts.includes(o.id)
                  ? ''
                  : o.id,
            );
          }}
        >
          {o.logo && (
            <img
              className="seerr-provider-logo"
              src={o.logo}
              alt=""
              onError={(e) => {
                e.currentTarget.hidden = true;
              }}
            />
          )}
          {o.name}
        </button>
      ))}
    </div>
  );
}
function OptionField({
  label,
  kind,
  section,
  selected,
  change,
  multi,
  searchable,
  region,
  keyboard,
}: {
  label: string;
  kind: 'movie' | 'tv';
  section: string;
  selected: string;
  change: (v: string) => void;
  multi?: boolean;
  searchable?: boolean;
  region?: string;
  keyboard?: (v: { value: string; change: (v: string) => void }) => void;
}) {
  const separator = ['providers', 'certifications'].includes(section) ? '|' : ',';
  const parts = selected.split(separator).filter(Boolean);
  const [query, setQuery] = useState('');
  const [options, setOptions] = useState<Option[]>([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let live = true;
    if (searchable && !query.trim()) {
      setOptions([]);
      return;
    }
    setBusy(true);
    setError('');
    const timer = setTimeout(
      () => {
        void call<unknown>('seerr_filter_options', {
          kind,
          section,
          query: searchable ? query.trim() : undefined,
          region,
        })
          .then((raw) => {
            if (!live) return;
            const data = raw as {
              results?: unknown[];
              certifications?: Record<string, { certification: string }[]>;
            };
            const list =
              section === 'certifications'
                ? data.certifications?.[region || 'US'] || []
                : Array.isArray(raw)
                  ? raw
                  : data.results || [];
            const result = list
              .map((v) => {
                const o = v as Record<string, unknown>;
                return {
                  logo:
                    typeof o.logoPath === 'string' && /^\/[\w-]+\.(jpg|png|webp)$/.test(o.logoPath)
                      ? `https://image.tmdb.org/t/p/w92${o.logoPath}`
                      : undefined,
                  id: String(o.id ?? o.iso_639_1 ?? o.iso_3166_1 ?? o.certification),
                  name: String(o.english_name || o.englishName || o.name || o.certification || ''),
                };
              })
              .filter((v) => v.name);
            result.forEach((v) => known.set(section + ':' + v.id, v.name));
            setOptions(result);
          })
          .catch((e) => live && setError(message(e)))
          .finally(() => live && setBusy(false));
      },
      searchable ? 350 : 0,
    );
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [kind, section, searchable ? query : '', region, version]);
  const filtered = searchable
    ? options
    : options.filter((v) => v.name.toLowerCase().includes(query.toLowerCase()));
  return (
    <fieldset>
      <legend>{label}</legend>
      <details className="seerr-filter-select">
        <summary>
          {selected
            ? parts
                .map(
                  (v) =>
                    known.get(section + ':' + v) || (section === 'regions' ? displayName(v, 'region') : v),
                )
                .join(', ')
            : 'Any'}
        </summary>
        <div className="seerr-filter-search">
          <input
            aria-label={`Search ${label.toLowerCase()}`}
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={searchable ? 'Start typing to search…' : 'Find an option…'}
          />
          {keyboard && (
            <button
              className="icon-button"
              aria-label={`Keyboard for ${label}`}
              onClick={() => keyboard({ value: query, change: setQuery })}
            >
              <KeyboardIcon />
            </button>
          )}
        </div>
        {selected && (
          <div className="seerr-filter-options">
            {parts.map((id) => (
              <button
                key={id}
                className="choice"
                aria-pressed="true"
                onClick={() =>
                  change(
                    selected
                      .split(separator)
                      .filter((v) => v !== id)
                      .join(separator),
                  )
                }
              >
                {known.get(section + ':' + id) || id}
                <X size={14} />
              </button>
            ))}
          </div>
        )}
        {busy ? (
          <p role="status">Loading options…</p>
        ) : error ? (
          <button className="pill secondary" onClick={() => setVersion((v) => v + 1)}>
            Retry options
          </button>
        ) : (
          <Choices
            options={filtered}
            selected={parts.join(',')}
            change={(value) => change(value.split(',').join(separator))}
            multi={multi}
          />
        )}
        {!busy && !error && !filtered.length && (
          <p>{searchable && !query ? 'Search to find options.' : 'No matches.'}</p>
        )}
      </details>
    </fieldset>
  );
}

function TextField({
  draft,
  update,
  label,
  field,
  placeholder,
  type = 'text',
  min,
  max,
  step,
}: {
  draft: Filters;
  update: (key: string, value: string) => void;
  label: string;
  field: string;
  placeholder?: string;
  type?: string;
  min?: number;
  max?: number;
  step?: number;
}) {
  return (
    <label className="seerr-filter-field">
      <span>{label}</span>
      <input
        aria-label={label}
        value={draft[field] || ''}
        placeholder={placeholder}
        type={type}
        min={min}
        max={max}
        step={step}
        onChange={(e) => update(field, e.target.value)}
      />
    </label>
  );
}
