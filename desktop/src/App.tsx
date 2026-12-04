import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { getCurrentWindow } from '@tauri-apps/api/window';
import { listen } from '@tauri-apps/api/event';
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  ArrowUpDown,
  Bookmark,
  Cast,
  LibraryBig,
  Check,
  Clock3,
  Download,
  EyeOff,
  FolderPlus,
  Heart,
  Keyboard as KeyboardIcon,
  Maximize,
  Minimize,
  Pencil,
  Play,
  Plus,
  Search,
  Settings as SettingsIcon,
  Trash2,
  X,
} from 'lucide-react';
import { activateFocused, enableRemoteFocusMode, focusTarget, isBackKey, moveFocus, useRemote } from './focus';
import {
  Brand,
  Hero,
  HeroCarousel,
  Keyboard,
  Listing,
  Login,
  OpenTitle,
  PlayButton,
  Shelf,
  StateMessage,
  ChoiceList,
  type HeroSlide,
} from './Theater';
import { SearchStatus } from './SearchPresentation';
import { Settings } from './Settings';
import { AddToCollectionModal, CollectionTitlesModal } from './Collections';
import { Seerr, SeerrDetails, UnifiedSeerrResults, type Connection, type Title } from './Seerr';
import { CombinedSeasonsSection, LibrarySeerrSection, useLibrarySeerr } from './LibrarySeerr';
import { Player, type Playing } from './Player';
import { ConnectSheet, type LocalPlaybackSnapshot } from './ConnectSheet';
import { GamepadBar, type ControlHint } from './GamepadBar';
import { resolveControllerStyle, useGamepad } from './gamepad';
import {
  call,
  isVideo,
  message,
  resolveColorTheme,
  resumeAt,
  seconds,
  uiScaleOption,
  type Details,
  type Downloads,
  type Home,
  type IncomingCommand,
  type IncomingPlay,
  type Item,
  type LibraryShelf,
  type LibraryShelvesResponse,
  type Page,
  type Preferences,
  type RemoteSession,
  type Session,
} from './model';

type Route =
  | { view: 'home' | 'library' | 'discover' | 'search' | 'saved' | 'downloads' | 'settings' | 'login' }
  | { view: 'details'; item: Item }
  | { view: 'seerr-title'; title: Title; connection: Connection };
const initialRoute: Route = { view: 'home' };
const emptyHome: Home = { libraries: [], resume: [], next: [], latest: [], later: [], suggestions: [] };
const functionBar = [
  { view: 'home', label: 'Home' },
  { view: 'library', label: 'Library' },
  { view: 'discover', label: 'Discover' },
  { view: 'saved', label: 'My list' },
  { view: 'downloads', label: 'Downloads' },
] as const;

const HERO_CAROUSEL_LIMIT = 6;

function buildHeroSlides(home: Home): HeroSlide[] {
  const resumeIds = new Set(home.resume.map((item) => item.Id));
  const seen = new Set<string>();
  const slides: HeroSlide[] = [];

  const interleaved: HeroSlide[] = [];
  const maxLen = Math.max(home.latest.length, home.suggestions.length);
  for (let i = 0; i < maxLen; i++) {
    if (home.latest[i]) interleaved.push({ item: home.latest[i], eyebrow: 'Recently Added' });
    if (home.suggestions[i]) interleaved.push({ item: home.suggestions[i], eyebrow: 'Featured' });
  }
  const primaryPool: HeroSlide[] = [
    ...interleaved,
    ...home.later.map((item) => ({ item, eyebrow: 'Watch Later' })),
    ...home.next.map((item) => ({ item, eyebrow: 'Next Up' })),
  ];

  const addMatching = (pool: HeroSlide[], predicate: (s: HeroSlide) => boolean) => {
    for (const candidate of pool) {
      if (slides.length >= HERO_CAROUSEL_LIMIT) return;
      if (seen.has(candidate.item.Id)) continue;
      if (!predicate(candidate)) continue;
      seen.add(candidate.item.Id);
      slides.push(candidate);
    }
  };

  // Prefer fresh library items (not already in Continue Watching) with full widescreen backdrops.
  addMatching(primaryPool, (s) => !resumeIds.has(s.item.Id) && !!s.item.Backdrop);
  addMatching(primaryPool, (s) => !resumeIds.has(s.item.Id));
  // Fallback only if the library has fewer than 6 non-resume items.
  if (slides.length < HERO_CAROUSEL_LIMIT) {
    addMatching(
      home.resume.map((item) => ({ item, eyebrow: 'Continue Watching' })),
      (s) => !!s.item.Backdrop,
    );
    addMatching(
      home.resume.map((item) => ({ item, eyebrow: 'Continue Watching' })),
      () => true,
    );
  }
  return slides;
}

export function App() {
  useRemote();
  const [session, setSession] = useState<Session>();
  const [route, setRoute] = useState<Route>(initialRoute);
  const [home, setHome] = useState(emptyHome);
  const [refresh, setRefresh] = useState(0);
  const [homeStatus, setHomeStatus] = useState({ busy: true, error: '' });
  const [playing, setPlaying] = useState<Playing>();
  const [connectOpen, setConnectOpen] = useState(false);
  const [connectSnapshot, setConnectSnapshot] = useState<LocalPlaybackSnapshot>();
  const [connectCount, setConnectCount] = useState(0);
  const [remoteSearch, setRemoteSearch] = useState('');
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [scrolled, setScrolled] = useState(false);
  const [toast, setToast] = useState('');
  const [launchError, setLaunchError] = useState('');
  const history = useRef<{ route: Route; focus?: string; scroll: number }[]>([]);
  const content = useRef<HTMLElement>(null);
  const finishFocus = useRef<string>(undefined);
  const activeFocus = () => (document.activeElement as HTMLElement | null)?.dataset.focusId;
  const toastTimer = useRef<number>(0);
  const returnScroll = useRef(0);
  const pendingFocus = useRef<{ id?: string; remaining: number }>(undefined);
  const profile = session?.profiles.find((p) => p.id === session.active);
  const preferences = session?.preferences;
  const uiScale = uiScaleOption(preferences?.ui_scale);
  const colorTheme = resolveColorTheme(preferences?.color_theme);
  const gamepadEnabled = preferences?.gamepad_enabled ?? true;
  const gamepadHintsEnabled = preferences?.gamepad_hints ?? true;

  const gamepad = useGamepad(gamepadEnabled, {
    onPrevTab: () => {
      if (!profile || playing) return;
      const current = functionBar.findIndex((entry) => entry.view === route.view);
      const nextIndex = current === -1 ? 0 : (current - 1 + functionBar.length) % functionBar.length;
      go({ view: functionBar[nextIndex].view }, true);
    },
    onNextTab: () => {
      if (!profile || playing) return;
      const current = functionBar.findIndex((entry) => entry.view === route.view);
      const nextIndex = current === -1 ? 0 : (current + 1) % functionBar.length;
      go({ view: functionBar[nextIndex].view }, true);
    },
    onSearch: () => {
      if (!profile || playing) return;
      go({ view: 'search' });
    },
    onSettings: () => {
      if (!profile || playing) return;
      go({ view: 'settings' });
    },
    onFullscreen: () => {
      void fullscreen();
    },
    onScroll: (direction) => {
      if (playing) return;
      content.current?.scrollBy({
        top: direction * Math.round((content.current.clientHeight || 600) * 0.65),
        behavior: 'smooth',
      });
    },
  });
  const controllerStyle = resolveControllerStyle(
    preferences?.gamepad_prompts,
    gamepad.detectedStyle,
  );
  const showGamepadBar = gamepadEnabled && gamepadHintsEnabled && gamepad.connected;

  useLayoutEffect(() => {
    const root = document.documentElement;
    root.style.setProperty('--ui-scale', String(uiScale.scale));
    root.dataset.uiScale = String(uiScale.level);
    root.dataset.theme = colorTheme.id;
  }, [uiScale.level, uiScale.scale, colorTheme.id]);

  const notify = useCallback((text: string) => {
    clearTimeout(toastTimer.current);
    setToast(text);
    toastTimer.current = window.setTimeout(() => setToast(''), 4200);
  }, []);
  const reload = () => setRefresh((r) => r + 1);
  function requestFocus(id?: string, scroll = 0) {
    pendingFocus.current = { id, remaining: 35 };
    returnScroll.current = scroll;
  }
  useEffect(() => {
    const timer = window.setInterval(() => {
      if (playing) return;
      const next = pendingFocus.current;
      if (!next) return;
      if (returnScroll.current && content.current && content.current.scrollHeight > returnScroll.current) {
        content.current.scrollTop = returnScroll.current;
        returnScroll.current = 0;
      }
      const found = focusTarget(next.id, !next.id || next.remaining <= 8);
      if (found || next.remaining-- <= 0) pendingFocus.current = undefined;
    }, 55);
    return () => clearInterval(timer);
  }, [playing]);

  function go(next: Route, top = false) {
    if (next.view === route.view && next.view !== 'details' && next.view !== 'seerr-title') return;
    if (top) history.current = [];
    else history.current.push({ route, focus: activeFocus(), scroll: content.current?.scrollTop ?? 0 });
    setRoute(next);
    setScrolled(false);
    content.current?.scrollTo(0, 0);
    requestFocus();
  }
  function back() {
    const old = history.current.pop();
    if (old) {
      setRoute(old.route);
      setScrolled(old.scroll > 20);
      requestFocus(old.focus, old.scroll);
    } else if (route.view !== 'home') go(initialRoute, true);
  }
  function updateSession(s: Session) {
    const sameProfile = session?.active === s.active;
    setSession(s);
    reload();
    if (!sameProfile || route.view === 'login') {
      setHome(emptyHome);
      setHomeStatus({ busy: true, error: '' });
      history.current = [];
      setRoute(initialRoute);
      requestFocus(s.active ? undefined : 'server-address');
    }
  }
  useEffect(() => {
    void call<Session>('session')
      .then((s) => {
        setSession(s);
        if (typeof s.fullscreen === 'boolean') setIsFullscreen(s.fullscreen);
        requestFocus(s.active ? undefined : 'server-address');
      })
      .catch((e) => setLaunchError(message(e)));
    return () => clearTimeout(toastTimer.current);
  }, []);
  useEffect(() => {
    let live = true;
    const sync = () => {
      void getCurrentWindow()
        .isFullscreen()
        .then((value) => {
          if (live) setIsFullscreen(value);
        })
        .catch(() => {});
    };
    sync();
    window.addEventListener('resize', sync);
    return () => {
      live = false;
      window.removeEventListener('resize', sync);
    };
  }, []);
  useEffect(() => {
    if (!session?.active) {
      setConnectCount(0);
      return;
    }
    let live = true;
    const poll = () => {
      void call<RemoteSession[]>('connect_devices')
        .then((list) => {
          if (live) setConnectCount(list.length);
        })
        .catch(() => {});
    };
    poll();
    const timer = window.setInterval(poll, 12_000);
    return () => {
      live = false;
      clearInterval(timer);
    };
  }, [session?.active]);

  useEffect(() => {
    let live = true;
    let unPlay: (() => void) | undefined;
    let unCommand: (() => void) | undefined;

    void listen<IncomingPlay>('connect:play', (event) => {
      if (!live) return;
      const { item, start_position_ticks, audio_stream_index, subtitle_stream_index } =
        event.payload;
      setConnectOpen(false);
      setConnectSnapshot(undefined);
      play(item, {
        position: start_position_ticks != null ? seconds(start_position_ticks) : undefined,
        audio: audio_stream_index ?? undefined,
        subtitle: subtitle_stream_index ?? undefined,
      });
      notify(`Playing “${item.Name}” via Findroid Connect`);
    }).then((unsub) => {
      if (live) unPlay = unsub;
      else unsub();
    });

    void listen<IncomingCommand>('connect:command', (event) => {
      if (!live) return;
      const args = event.payload.arguments ?? {};
      switch (event.payload.name) {
        case 'SendString': {
          const text = String(args.String ?? '').trim();
          if (text) {
            setPlaying(undefined);
            setConnectOpen(false);
            setRemoteSearch(text);
            go({ view: 'search' });
          }
          break;
        }
        case 'MoveUp':
          if (!playing) moveFocus('ArrowUp');
          break;
        case 'MoveDown':
          if (!playing) moveFocus('ArrowDown');
          break;
        case 'MoveLeft':
          if (!playing) moveFocus('ArrowLeft');
          break;
        case 'MoveRight':
          if (!playing) moveFocus('ArrowRight');
          break;
        case 'Select':
          if (!playing) activateFocused();
          break;
        case 'PageUp':
          if (!playing) {
            enableRemoteFocusMode();
            content.current?.scrollBy({
              top: -Math.round((content.current.clientHeight || 600) * 0.65),
              behavior: 'smooth',
            });
          }
          break;
        case 'PageDown':
          if (!playing) {
            enableRemoteFocusMode();
            content.current?.scrollBy({
              top: Math.round((content.current.clientHeight || 600) * 0.65),
              behavior: 'smooth',
            });
          }
          break;
        case 'GoToSearch':
          setPlaying(undefined);
          setConnectOpen(false);
          enableRemoteFocusMode();
          go({ view: 'search' });
          break;
        case 'GoToSettings':
          setPlaying(undefined);
          setConnectOpen(false);
          enableRemoteFocusMode();
          go({ view: 'settings' });
          break;
        case 'ToggleFullscreen':
          void fullscreen();
          break;
        case 'GoHome':
          setPlaying(undefined);
          setConnectOpen(false);
          enableRemoteFocusMode();
          go(initialRoute, true);
          break;
        case 'Back':
          if (connectOpen) {
            setConnectOpen(false);
          } else if (!playing) {
            enableRemoteFocusMode();
            back();
          }
          break;
        case 'DisplayMessage': {
          const text = String(args.Text ?? args.Header ?? '').trim();
          if (text) notify(text);
          break;
        }
      }
    }).then((unsub) => {
      if (live) unCommand = unsub;
      else unsub();
    });

    return () => {
      live = false;
      unPlay?.();
      unCommand?.();
    };
  });

  useEffect(() => {
    if (!session?.active) return;
    let current = true;
    void call<Home>('home')
      .then((value) => {
        if (current) {
          setHome(value);
          setHomeStatus({ busy: false, error: '' });
        }
      })
      .catch((e) => {
        if (current) setHomeStatus({ busy: false, error: message(e) });
      });
    return () => {
      current = false;
    };
  }, [session?.active, refresh]);

  async function fullscreen() {
    try {
      const current = await getCurrentWindow().isFullscreen();
      const next = await call<boolean>('set_fullscreen', { fullscreen: !current });
      setIsFullscreen(next);
    } catch (e) {
      notify(message(e));
    }
  }
  useEffect(() => {
    function key(e: KeyboardEvent) {
      if (e.defaultPrevented) return;
      if (e.key === 'F11') {
        e.preventDefault();
        void fullscreen();
      } else if (
        !playing &&
        (isBackKey(e.key) || (e.key === 'Backspace' && !(e.target instanceof HTMLInputElement)))
      ) {
        e.preventDefault();
        back();
      }
    }
    window.addEventListener('keydown', key);
    return () => window.removeEventListener('keydown', key);
  });

  const open = (item: Item) => go({ view: 'details', item });
  function play(item: Item, options: Omit<Playing, 'item'> = {}) {
    if (!isVideo(item)) {
      open(item);
      return;
    }
    if (!playing) finishFocus.current = activeFocus();
    setPlaying({ item, ...options });
    if (!options.offline && !options.next && item.Type === 'Episode' && item.SeriesId) {
      void call<Item | null>('next_episode', { id: item.Id, series: item.SeriesId })
        .then((next) => {
          if (next) setPlaying((old) => (old?.item.Id === item.Id ? { ...old, next } : old));
        })
        .catch(() => {});
    }
  }
  function closePlayer() {
    setPlaying(undefined);
    requestFocus(finishFocus.current);
    reload();
  }
  async function savePreferences(p: Preferences) {
    setSession((s) => (s ? { ...s, preferences: p } : s));
    try {
      await call('save_preferences', { preferences: p });
    } catch (e) {
      notify(message(e));
    }
  }
  async function changeItem(item: Item, action: string, enabled: boolean) {
    await call('item_action', { item, action, enabled });
    reload();
  }
  const fetchDownload = (item: Item) => {
    notify('Download started.');
    void call('download', { item }).catch((e) => notify(message(e)));
  };
  if (launchError) return <StateMessage title="Findroid couldn’t start" body={launchError} />;
  if (!session) return <StateMessage title="Opening Findroid…" />;
  if (!profile || !preferences || route.view === 'login') {
    return <Login onDone={updateSession} onBack={profile ? back : undefined} />;
  }
  const heroSlides = buildHeroSlides(home);
  const hasCinemaHero = (route.view === 'home' && heroSlides.length > 0) || route.view === 'details';
  const shelves = [
    { name: 'Continue Watching', items: home.resume, frame: true },
    { name: 'Next Up', items: home.next, frame: true },
    { name: 'Watch Later', items: home.later, frame: false },
    { name: 'Latest', items: home.latest, frame: false },
  ];
  const backgroundView =
    route.view === 'details' || route.view === 'seerr-title' ? history.current[0]?.route.view : route.view;
  const homeRows = preferences.rows
    .filter((row) => !preferences.hidden_rows.includes(row))
    .flatMap((name) => shelves.find((s) => s.name === name) ?? []);
  return (
    <>
      <div className={'shell' + (hasCinemaHero ? ' has-cinema-hero' : '')} inert={!!playing}>
        <header className="navigation" data-scrolled={scrolled || undefined} data-focus-row>
          <button
            className="brand-button"
            aria-label="Findroid Home"
            onClick={() => go(initialRoute, true)}
          >
            <Brand />
          </button>
          <nav aria-label="Main navigation">
            {functionBar.map(({ view, label }) => (
              <button
                key={view}
                className="nav-button"
                data-focus-id={'nav-' + view}
                aria-current={route.view === view ? 'page' : undefined}
                onClick={() => go({ view }, true)}
              >
                {label}
              </button>
            ))}
          </nav>
          <div className="nav-utils">
            <button
              className="icon-button connect-trigger"
              aria-label="Findroid Connect"
              data-focus-id="nav-connect"
              title="Findroid Connect"
              onClick={() => {
                setConnectSnapshot(undefined);
                setConnectOpen(true);
              }}
            >
              <Cast />
              {connectCount > 0 && <span className="connect-dot" aria-hidden="true" />}
            </button>
            <button
              className="icon-button"
              aria-label="Search"
              data-focus-id="nav-search"
              aria-current={route.view === 'search' ? 'page' : undefined}
              onClick={() => route.view === 'search' ? focusTarget('search-text') : go({ view: 'search' }, true)}
            >
              <Search />
            </button>
            <button
              className="profile-button"
              data-focus-id="nav-settings"
              aria-label={`Settings for ${profile.user}`}
              aria-current={route.view === 'settings' ? 'page' : undefined}
              onClick={() => go({ view: 'settings' }, true)}
            >
              <span className="avatar">{profile.user.charAt(0).toUpperCase() || 'F'}</span>
              <SettingsIcon />
            </button>
            <button
              className="icon-button"
              data-focus-id="nav-fullscreen"
              aria-label={isFullscreen ? 'Exit fullscreen' : 'Enter fullscreen'}
              aria-pressed={isFullscreen}
              title={isFullscreen ? 'Exit fullscreen (F11)' : 'Enter fullscreen (F11)'}
              onClick={() => void fullscreen()}
            >
              {isFullscreen ? <Minimize /> : <Maximize />}
            </button>
          </div>
        </header>
        <main
          className="content"
          ref={content}
          onScroll={(e) => {
            const next = e.currentTarget.scrollTop > 20;
            setScrolled((old) => (old === next ? old : next));
          }}
        >
          <div hidden={route.view === 'details' || route.view === 'seerr-title'}>
            {backgroundView === 'home' && (
              <>
                {heroSlides.length > 0 ? (
                  <HeroCarousel
                    slides={heroSlides}
                    paused={route.view !== 'home' || !!playing || connectOpen}
                    renderActions={(item) => (
                      <>
                        <PlayButton item={item} initial onClick={() => play(item)} />
                        <button
                          className="pill secondary hero-glass"
                          data-focus-id="feature-details"
                          onClick={() => open(item)}
                        >
                          Details
                          <ArrowRight />
                        </button>
                      </>
                    )}
                  />
                ) : (
                  <div className="page">
                    <h1>Home</h1>
                    <StateMessage
                      title={
                        homeStatus.busy
                          ? 'Loading your library…'
                          : homeStatus.error
                            ? 'Couldn’t reach Jellyfin'
                            : 'Your library is empty'
                      }
                      body={homeStatus.error || undefined}
                      action={
                        homeStatus.error ? (
                          <button className="pill secondary" data-initial onClick={reload}>
                            Retry
                          </button>
                        ) : !homeStatus.busy ? (
                          <button
                            data-initial
                            className="pill secondary"
                            onClick={() => go({ view: 'library' }, true)}
                          >
                            Open library
                          </button>
                        ) : undefined
                      }
                    />
                  </div>
                )}
                <div className="shelves">
                  {homeRows.map((s) => (
                    <Shelf key={s.name} {...s} onOpen={open} />
                  ))}
                </div>
              </>
            )}
            {backgroundView === 'library' && (
              <Browse
                libraries={home.libraries}
                onOpen={open}
                refresh={refresh}
                notify={notify}
              />
            )}
            {backgroundView === 'discover' && <Seerr key={profile.id} username={profile.user} />}
            {backgroundView === 'search' && (
              <Browse
                search
                initialQuery={remoteSearch}
                onSeerrOpen={(title, connection) => go({ view: 'seerr-title', title, connection })}
                onSeerrConnect={() => go({ view: 'discover' }, true)}
                onOpen={open}
                refresh={refresh}
              />
            )}
            {backgroundView === 'saved' && <Saved later={home.later} onOpen={open} refresh={refresh} />}
            {backgroundView === 'downloads' && (
              <DownloadShelf open={(item) => play(item, { offline: true })} notify={notify} />
            )}
            {backgroundView === 'settings' && (
              <Settings
                key={profile.id}
                profile={profile}
                profiles={session.profiles}
                preferences={preferences}
                gamepadStatus={gamepad.status}
                controllerStyle={controllerStyle}
                onPreferences={(p) => void savePreferences(p)}
                onSession={updateSession}
                add={() => go({ view: 'login' })}
                notify={notify}
              />
            )}
          </div>
          {route.view === 'details' && (
            <TitlePage
              key={route.item.Id}
              initial={route.item}
              later={home.later}
              back={back}
              open={open}
              play={play}
              change={changeItem}
              download={fetchDownload}
              openSeerr={(title, connection) => go({ view: 'seerr-title', title, connection })}
              openDiscover={() => go({ view: 'discover' }, true)}
              notify={notify}
            />
          )}
          {route.view === 'seerr-title' && (
            <SeerrDetails
              key={`${route.title.mediaType}-${route.title.id}`}
              title={route.title}
              connection={route.connection}
              backLabel="Back"
              open={(next) => go({ view: 'seerr-title', title: next, connection: route.connection })}
              close={() => back()}
              showRequests={() => go({ view: 'discover' }, true)}
            />
          )}
        </main>
      </div>
      {playing && (
        <Player
          key={playing.item.Id}
          playing={playing}
          preferences={preferences}
          close={closePlayer}
          next={(item) => play(item, { start: true })}
          fullscreen={() => void fullscreen()}
          gamepadBar={{ show: showGamepadBar, style: controllerStyle }}
          hasConnectDevices={connectCount > 0}
          onOpenConnect={(snapshot) => {
            setConnectSnapshot(snapshot);
            setConnectOpen(true);
          }}
        />
      )}
      {connectOpen && (
        <ConnectSheet
          currentPlayback={connectSnapshot}
          onClose={() => {
            setConnectOpen(false);
            setConnectSnapshot(undefined);
          }}
          onSent={(deviceName) => {
            setConnectOpen(false);
            setConnectSnapshot(undefined);
            if (playing) closePlayer();
            notify(`Sent playback to ${deviceName}.`);
          }}
          onPull={(item, position) => {
            setConnectOpen(false);
            setConnectSnapshot(undefined);
            play(item, { position });
            notify(`Pulled “${item.Name}” to this PC.`);
          }}
          notify={notify}
        />
      )}
      {!playing && showGamepadBar && (
        <GamepadBar hints={browseHints(route, history.current.length > 0)} style={controllerStyle} />
      )}
      {toast && (
        <div className="toast" role="status">
          {toast}
        </div>
      )}
    </>
  );
}

function browseHints(route: Route, hasHistory: boolean): ControlHint[] {
  if (route.view === 'details' || route.view === 'seerr-title') {
    return [
      { glyph: 'confirm', label: 'Select' },
      { glyph: 'back', label: 'Back' },
      { glyph: 'secondary', label: 'Search' },
    ];
  }
  if (route.view === 'settings') {
    return [
      { glyph: 'confirm', label: 'Select' },
      { glyph: 'bumpers', label: 'Sections' },
      { glyph: 'back', label: 'Back' },
    ];
  }
  if (route.view === 'search') {
    return [
      { glyph: 'confirm', label: 'Select' },
      { glyph: 'back', label: 'Back' },
    ];
  }
  return [
    { glyph: 'confirm', label: 'Select' },
    { glyph: 'bumpers', label: 'Tabs' },
    { glyph: 'secondary', label: 'Search' },
    ...(route.view !== 'home' || hasHistory ? [{ glyph: 'back' as const, label: 'Back' }] : []),
  ];
}

function sortDirectionLabel(kind: 'title' | 'date' | 'rating', descending: boolean) {
  if (kind === 'title') return descending ? 'Z–A' : 'A–Z';
  if (kind === 'rating') return descending ? 'High–Low' : 'Low–High';
  return descending ? 'Newest' : 'Oldest';
}

function Browse({
  libraries,
  search,
  initialQuery,
  onOpen,
  refresh,
  favorite,
  notify,
  onSeerrOpen,
  onSeerrConnect,
}: {
  onSeerrOpen?: (title: Title, connection: Connection) => void;
  onSeerrConnect?: () => void;
  libraries?: Item[];
  search?: boolean;
  initialQuery?: string;
  favorite?: boolean;
  onOpen: (i: Item) => void;
  refresh: number;
  notify?: (s: string) => void;
}) {
  const EXPLORE_KEY = '__explore__';
  const COLLECTIONS_KEY = '__collections__';
  const [parent, setParent] = useState<string | undefined>(() =>
    !search && !favorite ? EXPLORE_KEY : undefined,
  );
  const [creatingCollection, setCreatingCollection] = useState(false);
  const [shelvesData, setShelvesData] = useState<LibraryShelvesResponse>();
  const [shelvesBusy, setShelvesBusy] = useState(true);
  const [shelvesError, setShelvesError] = useState('');
  const [expandedShelfId, setExpandedShelfId] = useState<string | null>(null);
  const [query, setQuery] = useState(initialQuery ?? '');
  const [showAllSearch, setShowAllSearch] = useState(false);
  useEffect(() => {
    if (!search || initialQuery === undefined) return;
    setQuery(initialQuery);
    setPage(undefined);
    setStart(0);
    setShowAllSearch(false);
  }, [search, initialQuery]);
  const [keyboard, setKeyboard] = useState(false);
  const [sort, setSort] = useState('SortName');
  const [unwatched, setUnwatched] = useState(false);
  const [reverseOrder, setReverseOrder] = useState(false);
  // Collections show highest ratings first and oldest dates first.
  const descending = sort === 'CommunityRating' ? !reverseOrder : reverseOrder;
  const order = descending ? 'Descending' : 'Ascending';
  const directionLabel = sortDirectionLabel(
    sort === 'CommunityRating' ? 'rating' : sort === 'SortName' ? 'title' : 'date',
    descending,
  );
  const [page, setPage] = useState<Page>();
  const [start, setStart] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const loadMoreRef = useRef<HTMLDivElement>(null);
  const isExplore = !search && !favorite && parent === EXPLORE_KEY;
  const isCollections = parent === COLLECTIONS_KEY;
  const exploreScroll = useRef(0);
  const exploreOrigin = useRef<string>(undefined);
  function closeShelf() {
    setExpandedShelfId(null);
    requestAnimationFrame(() => {
      if (exploreOrigin.current) focusTarget(exploreOrigin.current);
      document.querySelector('.content')?.scrollTo(0, exploreScroll.current);
    });
  }
  const hasMore = !!page && page.items.length < (page.total ?? 0);
  const visibleLibraries = (libraries ?? []).filter((lib) => lib.Name.toLowerCase() !== 'collections');
  useEffect(() => {
    if (!isExplore) return;
    let current = true;
    setShelvesBusy(true);
    setShelvesError('');
    void call<LibraryShelvesResponse>('library_shelves')
      .then((res) => {
        if (current) setShelvesData(res);
      })
      .catch((e) => {
        if (current) setShelvesError(message(e));
      })
      .finally(() => {
        if (current) setShelvesBusy(false);
      });
    return () => {
      current = false;
    };
  }, [isExplore, refresh, retry]);
  useEffect(() => {
    if (isExplore) return;
    if (search && !query.trim()) {
      setPage(undefined);
      setBusy(false);
      setError('');
      return;
    }
    let current = true;
    setBusy(true);
    setError('');
    const timer = window.setTimeout(
      () => {
        void call<Page>('browse', {
          parent: isCollections ? null : (parent ?? null),
          search: search ? query.trim() : null,
          start,
          favorite: !!favorite,
          sort,
          order,
          unwatched,
          collectionsOnly: isCollections,
        })
          .then((next) => {
            if (!current) return;
            setPage((old) =>
              start && old
                ? {
                    ...next,
                    items: [
                      ...old.items,
                      ...next.items.filter((i) => !old.items.some((o) => o.Id === i.Id)),
                    ],
                  }
                : next,
            );
          })
          .catch((e) => {
            if (current) setError(message(e));
          })
          .finally(() => {
            if (current) setBusy(false);
          });
      },
      search ? 220 : 0,
    );
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [isExplore, parent, query, search, start, favorite, sort, order, unwatched, refresh, retry]);
  useEffect(() => {
    const sentinel = loadMoreRef.current;
    if (!sentinel || !hasMore || busy || error || !page) return;
    const scrollRoot = sentinel.closest('.content');
    let active = true;
    const observer = new IntersectionObserver(
      (entries) => {
        if (active && sentinel.isConnected && entries.some((entry) => entry.isIntersecting)) {
          setStart(page.items.length);
        }
      },
      { root: scrollRoot, rootMargin: '480px 0px' },
    );
    observer.observe(sentinel);
    return () => {
      active = false;
      observer.disconnect();
    };
  }, [hasMore, busy, error, page, showAllSearch]);
  function reset(action: () => void) {
    setShowAllSearch(false);
    setPage(undefined);
    setStart(0);
    action();
    document.querySelector('.content')?.scrollTo(0, 0);
  }
  const heading = favorite ? 'Favorites' : 'Library';
  const sorts = [
    ['SortName', 'Title'],
    ['DateCreated', 'Date added'],
    ['ProductionYear', 'Release year'],
    ['CommunityRating', 'Rating'],
  ];
  const sortIndex = Math.max(
    0,
    sorts.findIndex(([key]) => key === sort),
  );
  function closeKeyboard() {
    setKeyboard(false);
    focusTarget('search-text');
  }
  if (search) {
    const setSearchText = (value: string) => reset(() => setQuery(value));
    const libraryCount = page?.total ?? page?.items.length ?? 0;
    return (
      <section className="page search-page" onKeyDown={(event) => {
        if (keyboard && isBackKey(event.key)) {
          event.preventDefault();
          event.stopPropagation();
          closeKeyboard();
        }
      }}>
        <header className="search-header">
          <h1>Search</h1>
          <div className="search-field" data-focus-row>
            <Search aria-hidden="true" />
            <input
              type="text"
              data-initial
              data-focus-id="search-text"
              data-remote-text
              placeholder="Search movies and shows"
              aria-label="Search movies and shows"
              value={query}
              onChange={(event) => setSearchText(event.target.value)}
            />
            {query && (
              <button className="icon-button" aria-label="Clear search" onClick={() => {
                setSearchText('');
                focusTarget('search-text');
              }}>
                <X aria-hidden="true" />
              </button>
            )}
            <button
              className="icon-button search-keyboard-toggle"
              aria-label="On-screen keyboard"
              title="On-screen keyboard"
              aria-expanded={keyboard}
              onClick={() => {
                if (keyboard) closeKeyboard();
                else {
                  setKeyboard(true);
                  requestAnimationFrame(() => focusTarget('keyboard-start'));
                }
              }}
            >
              <KeyboardIcon aria-hidden="true" />
            </button>
          </div>
        </header>
        {keyboard && <Keyboard query={query} setQuery={setSearchText} close={closeKeyboard} />}
        {!query.trim() ? (
          <SearchStatus kind="idle" label="Find your next watch"
            detail="Search your Jellyfin library and Seerr together." />
        ) : (
          <>
            <section className="search-source" aria-labelledby="search-library-heading">
              <div className="search-source-header">
                <h2 id="search-library-heading"><LibraryBig aria-hidden="true" /> Your library</h2>
                {libraryCount > 5 && (
                  <button className="explore-see-all" aria-expanded={showAllSearch}
                    onClick={() => setShowAllSearch(!showAllSearch)}>
                    {showAllSearch ? 'Show fewer' : `See all ${libraryCount}`}
                    {!showAllSearch && <ArrowRight aria-hidden="true" />}
                  </button>
                )}
              </div>
              {!!page?.items.length && (showAllSearch ? (
                <Listing items={page.items} onOpen={onOpen} name="search-library" />
              ) : (
                <div className="search-library-preview" data-focus-row>
                  {page.items.slice(0, 5).map((item) => (
                    <OpenTitle key={item.Id} item={item} focusId={'search-library:' + item.Id}
                      onOpen={() => onOpen(item)} />
                  ))}
                </div>
              ))}
              {error ? (
                <SearchStatus kind="error" label="Couldn’t search your library" detail={error}
                  action={<button className="explore-see-all" onClick={() => setRetry((n) => n + 1)}>Retry</button>} />
              ) : !page ? (
                <SearchStatus kind="loading" label="Searching your library…" />
              ) : !page.items.length ? (
                <SearchStatus kind="empty" label="No matches in your library" />
              ) : busy ? (
                <SearchStatus kind="loading" label="Loading more library titles…" />
              ) : null}
              {showAllSearch && hasMore && <div ref={loadMoreRef} aria-hidden="true" />}
            </section>
            {onSeerrOpen && onSeerrConnect && (
              <div hidden={showAllSearch}>
                <UnifiedSeerrResults query={query.trim()} onOpen={onSeerrOpen} onConnect={onSeerrConnect} />
              </div>
            )}
          </>
        )}
      </section>
    );
  }

  return (
    <section
      className={'page browse' + (favorite ? ' favorites' : '')}
      onKeyDown={(event) => {
        if (expandedShelfId && isBackKey(event.key)) {
          event.preventDefault();
          event.stopPropagation();
          closeShelf();
        }
      }}
    >
      {!favorite && (
        <header className="page-header">
          <h1>{heading}</h1>
        </header>
      )}
        <div className="browse-toolbar">
          {!favorite && (
            <ChoiceList
              values={['Explore', 'All titles', 'Collections', ...visibleLibraries.map((i) => i.Name)]}
              active={
                isExplore
                  ? 'Explore'
                  : isCollections
                    ? 'Collections'
                    : (visibleLibraries.find((i) => i.Id === parent)?.Name ?? 'All titles')
              }
              onChange={(name) => {
                const nextParent =
                  name === 'Explore'
                    ? EXPLORE_KEY
                    : name === 'Collections'
                      ? COLLECTIONS_KEY
                      : visibleLibraries.find((i) => i.Name === name)?.Id;
                if (parent === nextParent && !expandedShelfId) return;
                reset(() => {
                  setExpandedShelfId(null);
                  setParent(nextParent);
                });
              }}
            />
          )}
          <div className="browse-options" data-focus-row>
            {(isCollections || isExplore) && (
              <button
                className="pill primary collection-new-btn"
                data-focus-id="new-collection"
                onClick={() => setCreatingCollection(true)}
              >
                <Plus aria-hidden="true" />
                New collection
              </button>
            )}
            {(!isExplore || expandedShelfId) && (
              <>
                <button
                  className="choice"
                  data-initial={!isExplore || undefined}
                  onClick={() => reset(() => setSort(sorts[(sortIndex + 1) % sorts.length][0]))}
                >
                  <ArrowUpDown aria-hidden="true" />
                  {sorts[sortIndex][1]}
                </button>
                <button
                  className="choice"
                  aria-label={`Sort order: ${directionLabel}`}
                  onClick={() => reset(() => setReverseOrder((value) => !value))}
                >
                  {reverseOrder ? <ArrowDown aria-hidden="true" /> : <ArrowUp aria-hidden="true" />}
                  {directionLabel}
                </button>
                {!isCollections && (
                  <button
                    className="choice"
                    aria-pressed={unwatched}
                    onClick={() => reset(() => setUnwatched(!unwatched))}
                  >
                    <EyeOff aria-hidden="true" />
                    Unwatched
                  </button>
                )}
              </>
            )}
          </div>
        </div>
      {isExplore ? (
        (() => {
          const activeShelf: LibraryShelf | undefined = expandedShelfId
            ? shelvesData?.shelves.find((s) => s.id === expandedShelfId)
            : undefined;
          if (shelvesBusy && !shelvesData) {
            return <StateMessage title="Organizing your library…" />;
          }
          if (shelvesError) {
            return (
              <StateMessage
                title="Couldn’t load library shelves"
                body={shelvesError}
                action={
                  <button className="pill secondary" onClick={() => setRetry((x) => x + 1)}>
                    Retry
                  </button>
                }
              />
            );
          }
          if (activeShelf) {
            const filtered = unwatched
              ? activeShelf.all.filter((i) => !i.UserData?.Played)
              : activeShelf.all;
            const sorted = [...filtered].sort((a, b) => {
              const dir = order === 'Ascending' ? 1 : -1;
              if (sort === 'ProductionYear') {
                return ((a.ProductionYear ?? 9999) - (b.ProductionYear ?? 9999)) * dir;
              }
              if (sort === 'CommunityRating') {
                return ((a.CommunityRating ?? 0) - (b.CommunityRating ?? 0)) * dir;
              }
              if (sort === 'DateCreated') {
                return (a.DateCreated ?? '').localeCompare(b.DateCreated ?? '') * dir;
              }
              return a.Name.localeCompare(b.Name) * dir;
            });
            return (
              <div className="explore-expanded">
                <div className="explore-expanded-head">
                  <button
                    type="button"
                    className="pill secondary"
                    data-focus-id="explore-back"
                    onClick={closeShelf}
                  >
                    <ArrowLeft />
                    Back to Explore
                  </button>
                  <div className="explore-expanded-title">
                    <h2>{activeShelf.title}</h2>
                    <span className="collection-count-pill">{sorted.length}</span>
                  </div>
                </div>
                {sorted.length ? (
                  <Listing items={sorted} onOpen={onOpen} name={activeShelf.title} />
                ) : (
                  <StateMessage title="No matching titles" />
                )}
              </div>
            );
          }
          const shelves = shelvesData?.shelves ?? [];
          if (!shelves.length) {
            return (
              <StateMessage
                title="No Explore shelves yet"
                body="Browse All titles or open a library folder."
              />
            );
          }
          return (
            <div className="explore-shelves">
              {shelves.map((shelf) => (
                <section key={shelf.id} className="explore-shelf">
                  <div className="explore-shelf-head">
                    <div className="explore-shelf-copy">
                      <h2>
                        {shelf.title}
                        <span className="collection-count-pill">{shelf.total}</span>
                      </h2>
                      {shelf.subtitle && <p>{shelf.subtitle}</p>}
                    </div>
                    <button
                      type="button"
                      className="explore-see-all"
                      data-focus-id={'explore-all-' + shelf.id}
                      onClick={() => {
                        if (shelf.id === 'collections') {
                          reset(() => setParent(COLLECTIONS_KEY));
                        } else {
                          exploreScroll.current = document.querySelector('.content')?.scrollTop ?? 0;
                          exploreOrigin.current = 'explore-all-' + shelf.id;
                          setExpandedShelfId(shelf.id);
                          requestAnimationFrame(() => focusTarget('explore-back'));
                        }
                      }}
                    >
                      See all
                      <ArrowRight aria-hidden="true" />
                    </button>
                  </div>
                  <div className="shelf-track explore-track" data-focus-row>
                    {shelf.items.map((item) => (
                      <OpenTitle
                        key={shelf.id + ':' + item.Id}
                        item={item}
                        focusId={'explore-' + shelf.id + ':' + item.Id}
                        onOpen={() => onOpen(item)}
                      />
                    ))}
                  </div>
                </section>
              ))}
            </div>
          );
        })()
      ) : (
        <>
          {busy && !page && (
            <StateMessage title={isCollections ? 'Loading collections…' : 'Loading titles…'} />
          )}
          {error && (
            <StateMessage
              title="Couldn’t load titles"
              body={error}
              action={
                <button className="pill secondary" onClick={() => setRetry((x) => x + 1)}>
                  Retry
                </button>
              }
            />
          )}
          {page &&
            (page.items.length ? (
              <Listing items={page.items} onOpen={onOpen} name={heading} />
            ) : isCollections ? (
              <StateMessage
                title="No collections yet"
                body="Group movies and TV shows into franchise collections like Star Wars or Pokémon."
                action={
                  <button className="pill primary" onClick={() => setCreatingCollection(true)}>
                    <Plus />
                    Create collection
                  </button>
                }
              />
            ) : (
              <StateMessage title="No matching titles" />
            ))}
          {hasMore && <div ref={loadMoreRef} className="seerr-page-end" aria-hidden="true" />}
          {busy && page && (
            <p className="seerr-hint" role="status">
              Loading more titles…
            </p>
          )}
        </>
      )}
      {creatingCollection && (
        <CollectionTitlesModal
          mode="create"
          onDone={() => setRetry((x) => x + 1)}
          onClose={() => setCreatingCollection(false)}
          notify={notify ?? (() => {})}
        />
      )}
    </section>
  );
}

function Saved({ later, refresh, onOpen }: { later: Item[]; refresh: number; onOpen: (i: Item) => void }) {
  const [tab, setTab] = useState('Watch Later');
  return (
    <section className="page saved">
      <header className="page-header">
        <h1>My list</h1>
      </header>
      <ChoiceList values={['Watch Later', 'Favorites']} active={tab} onChange={setTab} />
      {tab === 'Favorites' ? (
        <Browse favorite onOpen={onOpen} refresh={refresh} />
      ) : later.length ? (
        <Listing items={later} onOpen={onOpen} name="saved" />
      ) : (
        <StateMessage title="Nothing saved for later" body="Use Watch Later on a title to add it here." />
      )}
    </section>
  );
}

function TitlePage({
  initial,
  later,
  open,
  play,
  change,
  back,
  download,
  openSeerr,
  openDiscover,
  notify,
}: {
  initial: Item;
  later: Item[];
  open: (i: Item) => void;
  play: (i: Item, options?: Omit<Playing, 'item'>) => void;
  change: (i: Item, a: string, on: boolean) => Promise<void>;
  back: () => void;
  download: (i: Item) => void;
  openSeerr: (title: Title, connection: Connection) => void;
  openDiscover: () => void;
  notify: (s: string) => void;
}) {
  const [detail, setDetail] = useState<Details>({ item: initial, children: [] });
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [refresh, setRefresh] = useState(0);
  const [showAddToCollection, setShowAddToCollection] = useState(false);
  const [showAddTitlesToBoxSet, setShowAddTitlesToBoxSet] = useState(false);
  const [editingCollection, setEditingCollection] = useState(false);
  const [collectionSort, setCollectionSort] = useState<'year' | 'title' | 'rating' | 'default'>('year');
  const [collectionOrder, setCollectionOrder] = useState<'asc' | 'desc'>('asc');
  const [collectionUnwatched, setCollectionUnwatched] = useState(false);
  const [confirmDeleteCollection, setConfirmDeleteCollection] = useState(false);
  const { item, children } = detail;
  const saved = later.some((i) => i.Id === item.Id);
  const seerr = useLibrarySeerr(item, !loading);
  useEffect(() => {
    let current = true;
    void call<Details>('details', { id: initial.Id })
      .then((data) => {
        if (current) {
          setDetail(data);
          setError('');
        }
      })
      .catch((e) => {
        if (current) setError(message(e));
      })
      .finally(() => {
        if (current) setLoading(false);
      });
    return () => {
      current = false;
    };
  }, [initial.Id, refresh]);
  async function action(key: 'favorite' | 'played' | 'later', on: boolean) {
    try {
      await change(item, key, on);
      if (key !== 'later')
        setDetail((d) => ({
          ...d,
          item: {
            ...d.item,
            UserData: { ...d.item.UserData, [key === 'favorite' ? 'IsFavorite' : 'Played']: on },
          },
        }));
    } catch (e) {
      notify(message(e));
    }
  }
  const titleChildren = item.Type === 'Series' ? 'Seasons' : item.Type === 'Season' ? 'Episodes' : 'Titles';
  const collectionBackdrops =
    item.Type === 'BoxSet'
      ? Array.from(
          new Set(
            children
              .map((c) => c.Backdrop || c.Frame || c.Poster)
              .filter((u): u is string => !!u),
          ),
        )
      : undefined;
  function childOpen(i: Item) {
    const index = children.findIndex((e) => e.Id === i.Id);
    if (i.Type === 'Episode') play(i, { next: children[index + 1] });
    else open(i);
  }
  return (
    <div className="title-view">
      <div className="hero-back">
        <button
          className="pill quiet"
          data-focus-id="title-back"
          data-initial={(!isVideo(item) && !children.length) || undefined}
          onClick={back}
        >
          <ArrowLeft />
          Back
        </button>
      </div>
      <Hero
        item={item}
        compact
        showProgress
        backdrops={collectionBackdrops?.length ? collectionBackdrops : undefined}
      >
        {isVideo(item) && <PlayButton item={item} initial onClick={() => play(item)} />}
        {isVideo(item) && resumeAt(item) > 0 && (
          <button className="pill secondary hero-glass" onClick={() => play(item, { start: true })}>
            <Play />
            Start over
          </button>
        )}
        {!isVideo(item) && children.length > 0 && (
          <button className="pill primary" data-initial onClick={() => childOpen(children[0])}>
            Browse {titleChildren.toLowerCase()}
            <ArrowRight />
          </button>
        )}
        {item.Type === 'BoxSet' && (
          <button
            className="pill secondary hero-glass"
            data-focus-id="collection-add-titles"
            onClick={() => setShowAddTitlesToBoxSet(true)}
          >
            <Plus />
            Add titles
          </button>
        )}
        {item.Type !== 'Person' && (
          <div className="action-dock">
            {item.Type !== 'BoxSet' && (
              <button
                className="icon-button action-icon"
                data-focus-id="title-add-collection"
                aria-label="Add to collection"
                title="Add to collection"
                onClick={() => setShowAddToCollection(true)}
              >
                <FolderPlus />
              </button>
            )}
            <button
              className="icon-button action-icon"
              data-focus-id="title-watch-later"
              aria-label={saved ? 'Remove from Watch Later' : 'Watch Later'}
              title={saved ? 'Remove from Watch Later' : 'Watch Later'}
              aria-pressed={saved}
              onClick={() => void action('later', !saved)}
            >
              <Bookmark />
            </button>
            <button
              className="icon-button action-icon"
              data-focus-id="title-favorite"
              aria-label={item.UserData?.IsFavorite ? 'Remove favorite' : 'Add favorite'}
              title={item.UserData?.IsFavorite ? 'Remove favorite' : 'Add favorite'}
              aria-pressed={!!item.UserData?.IsFavorite}
              onClick={() => void action('favorite', !item.UserData?.IsFavorite)}
            >
              <Heart />
            </button>
            {item.Type === 'BoxSet' && (
              <button
                className="icon-button action-icon"
                data-focus-id="collection-delete"
                aria-label="Delete collection"
                title="Delete collection"
                onClick={() => setConfirmDeleteCollection(true)}
              >
                <Trash2 />
              </button>
            )}
            {isVideo(item) && (
              <>
                <button
                  className="icon-button action-icon"
                  aria-label={item.UserData?.Played ? 'Mark unwatched' : 'Mark watched'}
                  title={item.UserData?.Played ? 'Mark unwatched' : 'Mark watched'}
                  aria-pressed={!!item.UserData?.Played}
                  onClick={() => void action('played', !item.UserData?.Played)}
                >
                  <Check />
                </button>
                <button
                  className="icon-button action-icon"
                  aria-label="Download"
                  title="Download"
                  onClick={() => download(item)}
                >
                  <Download />
                </button>
              </>
            )}
          </div>
        )}
      </Hero>
      <div className="shelves">
        {confirmDeleteCollection && item.Type === 'BoxSet' && (
          <div className="confirm" role="alert">
            <p>Delete the “{item.Name}” collection? Your movies and shows will stay in your library.</p>
            <button className="pill secondary" onClick={() => setConfirmDeleteCollection(false)}>
              Cancel
            </button>
            <button
              className="pill primary"
              onClick={() => {
                void call('delete_collection', { collectionId: item.Id })
                  .then(() => {
                    notify(`Deleted collection “${item.Name}”`);
                    back();
                  })
                  .catch((e) => notify(message(e)));
              }}
            >
              Delete collection
            </button>
          </div>
        )}
        {loading && !children.length && !isVideo(item) && (
          <StateMessage title={`Loading ${titleChildren.toLowerCase()}…`} />
        )}
        {error && (
          <StateMessage
            title="Couldn’t load title details"
            body={error}
            action={
              <button
                className="pill secondary"
                onClick={() => {
                  setLoading(true);
                  setRefresh((x) => x + 1);
                }}
              >
                Retry
              </button>
            }
          />
        )}
        {item.Type === 'Series' && seerr.match ? (
          <CombinedSeasonsSection
            jellyfinSeasons={children}
            seerr={seerr.match}
            onOpenSeason={open}
            onRefreshSeerr={seerr.refreshTitle}
            onOpenDiscover={openDiscover}
            notify={notify}
          />
        ) : item.Type === 'BoxSet' ? (
          (() => {
            const sortOptions: { key: 'year' | 'title' | 'rating' | 'default'; label: string }[] = [
              { key: 'year', label: 'Release year' },
              { key: 'title', label: 'Title' },
              { key: 'rating', label: 'Rating' },
              { key: 'default', label: 'Jellyfin order' },
            ];
            const sortIdx = Math.max(
              0,
              sortOptions.findIndex((o) => o.key === collectionSort),
            );
            const filtered = collectionUnwatched
              ? children.filter((c) => !c.UserData?.Played)
              : children;
            const sortedChildren = [...filtered].sort((a, b) => {
              const dir = collectionOrder === 'asc' ? 1 : -1;
              if (collectionSort === 'year') {
                const ya = a.ProductionYear ?? 9999;
                const yb = b.ProductionYear ?? 9999;
                if (ya !== yb) return (ya - yb) * dir;
                return a.Name.localeCompare(b.Name) * dir;
              }
              if (collectionSort === 'title') {
                return a.Name.localeCompare(b.Name) * dir;
              }
              if (collectionSort === 'rating') {
                const ra = a.CommunityRating ?? 0;
                const rb = b.CommunityRating ?? 0;
                if (ra !== rb) return (rb - ra) * dir;
                return a.Name.localeCompare(b.Name);
              }
              return collectionOrder === 'asc' ? 0 : -1;
            });
            const orderLabel = sortDirectionLabel(
              collectionSort === 'title' || collectionSort === 'rating' ? collectionSort : 'date',
              collectionSort === 'rating' ? collectionOrder === 'asc' : collectionOrder === 'desc',
            );
            return (
          <section className="collection-items-section">
            <div className="collection-items-head">
              <h2>
                {titleChildren}
                {children.length > 0 && (
                  <span className="collection-count-pill">
                    {collectionUnwatched ? `${sortedChildren.length} / ${children.length}` : children.length}
                  </span>
                )}
              </h2>
              {children.length > 0 && (
                <div className="collection-items-controls" data-focus-row>
                  <button
                    type="button"
                    className="choice"
                    onClick={() =>
                      setCollectionSort(sortOptions[(sortIdx + 1) % sortOptions.length].key)
                    }
                  >
                    <ArrowUpDown aria-hidden="true" />
                    {sortOptions[sortIdx].label}
                  </button>
                  <button
                    type="button"
                    className="choice"
                    aria-label={`Sort order: ${orderLabel}`}
                    onClick={() =>
                      setCollectionOrder((o) => (o === 'asc' ? 'desc' : 'asc'))
                    }
                  >
                    {collectionOrder === 'asc' ? (
                      <ArrowUp aria-hidden="true" />
                    ) : (
                      <ArrowDown aria-hidden="true" />
                    )}
                    {orderLabel}
                  </button>
                  <button
                    type="button"
                    className="choice"
                    aria-pressed={collectionUnwatched}
                    onClick={() => setCollectionUnwatched((v) => !v)}
                  >
                    <EyeOff aria-hidden="true" />
                    Unwatched
                  </button>
                  <button
                    type="button"
                    className="choice"
                    aria-pressed={editingCollection}
                    onClick={() => setEditingCollection((v) => !v)}
                  >
                    <Pencil aria-hidden="true" />
                    {editingCollection ? 'Done editing' : 'Edit items'}
                  </button>
                </div>
              )}
            </div>
            {sortedChildren.length > 0 ? (
              <div className="tiles collection-tiles">
                {sortedChildren.map((child) => (
                  <div key={child.Id} className="collection-item-wrap">
                    <button
                      type="button"
                      className="tile"
                      data-focus-id={'collection-item:' + child.Id}
                      onClick={() => childOpen(child)}
                    >
                      <div className="tile-image">
                        <div className="art">
                          {child.Poster || child.Frame ? (
                            <img src={child.Poster || child.Frame} alt="" loading="lazy" />
                          ) : null}
                        </div>
                      </div>
                      <span className="tile-title">{child.Name}</span>
                      <span className="tile-meta">
                        {[child.Type === 'Series' ? 'TV show' : child.Type, child.ProductionYear]
                          .filter(Boolean)
                          .join(' · ')}
                      </span>
                    </button>
                    {editingCollection && (
                      <button
                        type="button"
                        className="collection-remove-btn"
                        aria-label={`Remove ${child.Name} from ${item.Name}`}
                        onClick={() => {
                          void call('remove_from_collection', {
                            collectionId: item.Id,
                            itemIds: [child.Id],
                          })
                            .then(() => {
                              notify(`Removed “${child.Name}” from ${item.Name}`);
                              setRefresh((x) => x + 1);
                            })
                            .catch((e) => notify(message(e)));
                        }}
                      >
                        <X aria-hidden="true" />
                        Remove
                      </button>
                    )}
                  </div>
                ))}
              </div>
            ) : children.length > 0 && collectionUnwatched ? (
              <StateMessage
                title="All titles watched"
                body="Turn off the Unwatched filter to see every title in this collection."
                action={
                  <button className="pill secondary" onClick={() => setCollectionUnwatched(false)}>
                    Show all titles
                  </button>
                }
              />
            ) : !loading ? (
              <StateMessage
                title="This collection is empty"
                body="Add movies or TV shows to start building this collection."
                action={
                  <button className="pill primary" onClick={() => setShowAddTitlesToBoxSet(true)}>
                    <Plus />
                    Add titles
                  </button>
                }
              />
            ) : null}
          </section>
            );
          })()
        ) : (
          <Shelf name={titleChildren} items={children} frame={item.Type === 'Season'} onOpen={open} />
        )}
        <Shelf
          name="Cast"
          items={item.People?.slice(0, 18) ?? []}
          onOpen={(p) => open({ ...p, Type: 'Person' })}
        />
      </div>
      {showAddToCollection && (
        <AddToCollectionModal
          item={item}
          onClose={() => setShowAddToCollection(false)}
          notify={notify}
        />
      )}
      {showAddTitlesToBoxSet && item.Type === 'BoxSet' && (
        <CollectionTitlesModal
          mode="add"
          collectionId={item.Id}
          collectionName={item.Name}
          existingIds={children.map((c) => c.Id)}
          onDone={() => setRefresh((x) => x + 1)}
          onClose={() => setShowAddTitlesToBoxSet(false)}
          notify={notify}
        />
      )}
      {(item.Type === 'Series' || item.Type === 'Movie') && (
        <LibrarySeerrSection
          seerr={seerr.match}
          loading={seerr.loading}
          error={seerr.error}
          retry={seerr.retry}
          openTitle={openSeerr}
        />
      )}
    </div>
  );
}

function DownloadShelf({ open, notify }: { open: (i: Item) => void; notify: (s: string) => void }) {
  const [data, setData] = useState<Downloads>();
  const [error, setError] = useState('');
  useEffect(() => {
    let current = true;
    const poll = () =>
      void call<Downloads>('downloads')
        .then((d) => {
          if (current) {
            setData(d);
            setError('');
          }
        })
        .catch((e) => {
          if (current) setError(message(e));
        });
    poll();
    const timer = setInterval(poll, 1000);
    return () => {
      current = false;
      clearInterval(timer);
    };
  }, []);
  const remove = (id: string) => void call('remove_download', { id }).catch((e) => notify(message(e)));
  return (
    <section className="page">
      <header className="page-header">
        <h1>Downloads</h1>
      </header>
      {error && <StateMessage title="Couldn’t read downloads" body={error} />}
      {!error && !data && <StateMessage title="Loading downloads…" />}
      {data && (
        <>
          {!data.items.length && !data.inflight.length && (
            <StateMessage
              title="No downloads yet"
              body="Download a movie or episode from its details page to watch offline."
            />
          )}
          <ul className="settings-list downloads">
            {data.inflight.map((job, i) => (
              <li key={job.id}>
                <div>
                  <strong>
                    Downloading{job.total ? ` · ${Math.round((100 * job.received) / job.total)}%` : ''}
                  </strong>
                  <small>{(job.received / 1_000_000).toFixed(1)} MB received</small>
                </div>
                <button
                  className="pill secondary"
                  data-initial={i === 0 || undefined}
                  onClick={() => remove(job.id)}
                >
                  Cancel
                </button>
              </li>
            ))}
            {data.items.map((item, i) => (
              <li key={item.Id}>
                <div>
                  <strong>{item.Name}</strong>
                  <small>{((item.OfflineBytes ?? 0) / 1_000_000).toFixed(1)} MB</small>
                </div>
                <div className="actions" data-focus-row>
                  <button
                    className="pill primary"
                    data-initial={i === 0 || undefined}
                    data-focus-id={'offline:' + item.Id}
                    onClick={() => open(item)}
                  >
                    {resumeAt(item) > 0 ? <Clock3 /> : <Play />}
                    {resumeAt(item) > 0 ? 'Resume' : 'Play offline'}
                  </button>
                  <button
                    className="icon-button"
                    aria-label={`Delete download for ${item.Name}`}
                    onClick={() => remove(item.Id)}
                  >
                    <Trash2 />
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}
