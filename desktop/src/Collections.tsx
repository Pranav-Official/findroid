import { useEffect, useState, type FormEvent } from 'react';
import { Check, FolderPlus, Plus, Search, X } from 'lucide-react';
import { isBackKey } from './focus';
import { Artwork } from './Theater';
import { call, message, type Item, type Page } from './model';

type CollectionItem = Item & { InCollection?: boolean };

export function AddToCollectionModal({
  item,
  onClose,
  notify,
}: {
  item: Item;
  onClose: () => void;
  notify: (text: string) => void;
}) {
  const [collections, setCollections] = useState<CollectionItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [addedIds, setAddedIds] = useState<Set<string>>(() => new Set());
  const [newName, setNewName] = useState('');
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    let active = true;
    void call<CollectionItem[]>('list_collections', { itemId: item.Id })
      .then((list) => {
        if (!active) return;
        setCollections(list);
        setAddedIds(new Set(list.filter((c) => c.InCollection).map((c) => c.Id)));
      })
      .catch((e) => {
        if (active) setError(message(e));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [item.Id]);

  async function toggleCollection(collection: CollectionItem) {
    if (busyId) return;
    const isAdded = addedIds.has(collection.Id);
    setBusyId(collection.Id);
    setError('');
    try {
      if (isAdded) {
        await call('remove_from_collection', {
          collectionId: collection.Id,
          itemIds: [item.Id],
        });
        setAddedIds((prev) => {
          const next = new Set(prev);
          next.delete(collection.Id);
          return next;
        });
        setCollections((prev) =>
          prev.map((c) =>
            c.Id === collection.Id && typeof c.ChildCount === 'number'
              ? { ...c, ChildCount: Math.max(0, c.ChildCount - 1) }
              : c,
          ),
        );
        notify(`Removed “${item.Name}” from ${collection.Name}`);
      } else {
        await call('add_to_collection', {
          collectionId: collection.Id,
          itemIds: [item.Id],
        });
        setAddedIds((prev) => new Set(prev).add(collection.Id));
        setCollections((prev) =>
          prev.map((c) =>
            c.Id === collection.Id && typeof c.ChildCount === 'number'
              ? { ...c, ChildCount: c.ChildCount + 1 }
              : c,
          ),
        );
        notify(`Added “${item.Name}” to ${collection.Name}`);
      }
    } catch (e) {
      setError(message(e));
    } finally {
      setBusyId(null);
    }
  }

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    const name = newName.trim();
    if (!name || creating) return;
    setCreating(true);
    setError('');
    try {
      await call('create_collection', { name, ids: [item.Id] });
      notify(`Created “${name}” with ${item.Name}`);
      onClose();
    } catch (err) {
      setError(message(err));
      setCreating(false);
    }
  }

  return (
    <div
      className="collection-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={`Add ${item.Name} to collection`}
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
      <div className="collection-modal">
        <header className="collection-modal-head">
          <div>
            <h2>Add to collection</h2>
            <p className="collection-modal-sub">{item.Name}</p>
          </div>
          <button
            type="button"
            className="icon-button"
            aria-label="Close"
            onClick={onClose}
          >
            <X />
          </button>
        </header>

        <form className="collection-create-row" onSubmit={(e) => void handleCreate(e)}>
          <input
            type="text"
            placeholder="New collection (e.g. Star Wars, Pokémon)…"
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
            disabled={creating}
            autoFocus
          />
          <button
            type="submit"
            className="pill primary"
            disabled={!newName.trim() || creating}
          >
            <Plus />
            {creating ? 'Creating…' : 'Create & add'}
          </button>
        </form>

        {error && <p className="collection-error">{error}</p>}

        <div className="collection-list">
          {loading ? (
            <p className="collection-empty">Loading collections…</p>
          ) : collections.length === 0 ? (
            <p className="collection-empty">
              No collections yet. Create one above to start grouping movies and shows together.
            </p>
          ) : (
            collections.map((c) => {
              const added = addedIds.has(c.Id);
              const busy = busyId === c.Id;
              return (
                <button
                  key={c.Id}
                  type="button"
                  className={'collection-pick-row' + (added ? ' is-added' : '')}
                  aria-pressed={added}
                  disabled={busy}
                  onClick={() => void toggleCollection(c)}
                >
                  <Artwork src={c.Poster || c.Frame} className="collection-pick-art" />
                  <span className="collection-pick-copy">
                    <strong>{c.Name}</strong>
                    <small>
                      {typeof c.ChildCount === 'number'
                        ? `${c.ChildCount} ${c.ChildCount === 1 ? 'title' : 'titles'}`
                        : 'Collection'}
                    </small>
                  </span>
                  <span className={'collection-pick-badge' + (added ? ' is-added' : '')}>
                    {added ? (
                      <>
                        <Check /> Added
                      </>
                    ) : busy ? (
                      'Updating…'
                    ) : (
                      <>
                        <FolderPlus /> Add
                      </>
                    )}
                  </span>
                </button>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
}

export function CollectionTitlesModal({
  mode,
  collectionId,
  collectionName,
  existingIds = [],
  onDone,
  onClose,
  notify,
}: {
  mode: 'create' | 'add';
  collectionId?: string;
  collectionName?: string;
  existingIds?: string[];
  onDone: () => void;
  onClose: () => void;
  notify: (text: string) => void;
}) {
  const [name, setName] = useState(collectionName ?? '');
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<Item[]>([]);
  const [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState<Item[]>([]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  const existingSet = new Set(existingIds);

  useEffect(() => {
    let active = true;
    setLoading(true);
    const timer = window.setTimeout(() => {
      void call<Page>('browse', {
        parent: null,
        search: query.trim() || null,
        start: 0,
        favorite: false,
        sort: 'SortName',
        order: 'Ascending',
        unwatched: false,
        collectionsOnly: false,
      })
        .then((page) => {
          if (!active) return;
          setResults(
            page.items.filter((i) => i.Type !== 'BoxSet' && !existingSet.has(i.Id)),
          );
        })
        .catch((e) => {
          if (active) setError(message(e));
        })
        .finally(() => {
          if (active) setLoading(false);
        });
    }, query.trim() ? 180 : 0);
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [query]);

  function toggle(item: Item) {
    setSelected((prev) =>
      prev.some((x) => x.Id === item.Id)
        ? prev.filter((x) => x.Id !== item.Id)
        : [...prev, item],
    );
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (saving) return;
    setSaving(true);
    setError('');
    try {
      if (mode === 'create') {
        const trimmed = name.trim();
        if (!trimmed) {
          setError('Enter a collection name.');
          setSaving(false);
          return;
        }
        await call('create_collection', {
          name: trimmed,
          ids: selected.map((i) => i.Id),
        });
        notify(`Created collection “${trimmed}”`);
      } else if (collectionId) {
        if (!selected.length) {
          setError('Select at least one title to add.');
          setSaving(false);
          return;
        }
        await call('add_to_collection', {
          collectionId,
          itemIds: selected.map((i) => i.Id),
        });
        notify(
          `Added ${selected.length} ${selected.length === 1 ? 'title' : 'titles'} to ${collectionName ?? 'collection'}`,
        );
      }
      onDone();
      onClose();
    } catch (err) {
      setError(message(err));
      setSaving(false);
    }
  }

  return (
    <div
      className="collection-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={mode === 'create' ? 'New collection' : `Add titles to ${collectionName}`}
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
      <form className="collection-modal collection-modal-wide" onSubmit={(e) => void submit(e)}>
        <header className="collection-modal-head">
          <div>
            <h2>{mode === 'create' ? 'New collection' : `Add titles to ${collectionName}`}</h2>
            <p className="collection-modal-sub">
              Group movies and TV shows into one Jellyfin collection.
            </p>
          </div>
          <button type="button" className="icon-button" aria-label="Close" onClick={onClose}>
            <X />
          </button>
        </header>

        {mode === 'create' && (
          <label className="collection-field">
            <span>Collection name</span>
            <input
              type="text"
              placeholder="e.g. Star Wars, Pokémon, Studio Ghibli…"
              value={name}
              onChange={(e) => setName(e.target.value)}
              autoFocus
            />
          </label>
        )}

        <div className="collection-search-box">
          <Search aria-hidden="true" />
          <input
            type="text"
            placeholder="Filter movies and TV shows in your library…"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            autoFocus={mode === 'add'}
          />
          {query && (
            <button type="button" className="icon-button" aria-label="Clear filter" onClick={() => setQuery('')}>
              <X />
            </button>
          )}
        </div>

        {error && <p className="collection-error">{error}</p>}

        <div className="collection-picker-grid">
          {loading ? (
            <p className="collection-empty">Loading library titles…</p>
          ) : results.length === 0 ? (
            <p className="collection-empty">No matching titles found.</p>
          ) : (
            results.slice(0, 36).map((item) => {
              const isSelected = selected.some((x) => x.Id === item.Id);
              return (
                <button
                  key={item.Id}
                  type="button"
                  className={'collection-picker-card' + (isSelected ? ' is-selected' : '')}
                  aria-pressed={isSelected}
                  onClick={() => toggle(item)}
                >
                  <div className="collection-picker-art">
                    <Artwork src={item.Poster || item.Frame} />
                    {isSelected && (
                      <span className="collection-picker-check" aria-hidden="true">
                        <Check />
                      </span>
                    )}
                  </div>
                  <strong>{item.Name}</strong>
                  <small>
                    {[item.Type === 'Series' ? 'TV show' : item.Type, item.ProductionYear]
                      .filter(Boolean)
                      .join(' · ')}
                  </small>
                </button>
              );
            })
          )}
        </div>

        <footer className="collection-modal-foot">
          <span className="collection-selected-count">
            {selected.length
              ? `${selected.length} ${selected.length === 1 ? 'title' : 'titles'} selected`
              : mode === 'create'
                ? 'Optional: select titles now or add them later'
                : 'Select titles to add'}
          </span>
          <div className="collection-modal-actions">
            <button type="button" className="pill secondary" onClick={onClose}>
              Cancel
            </button>
            <button
              type="submit"
              className="pill primary"
              disabled={
                saving ||
                (mode === 'create' ? !name.trim() : selected.length === 0)
              }
            >
              {saving
                ? 'Saving…'
                : mode === 'create'
                  ? 'Create collection'
                  : `Add ${selected.length || ''} ${selected.length === 1 ? 'title' : 'titles'}`}
            </button>
          </div>
        </footer>
      </form>
    </div>
  );
}
