import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import CarView from './CarView';
import FiltersView from './FiltersView';
import Icon from './Icon';
import { api, filterCount, filterStations, km, kmText, loadCar, locate, NO_FILTERS, saveCar, statusOf, type Car, type Filters, type LiveMap, type Spot, type Station, type Trip } from './lib';
import MapView, { SRI_LANKA, type Focus } from './MapView';
import Sheet, { sheetHeight, TABS, type Snap } from './Sheet';
import SpotInput from './SpotInput';
import StationDetails from './StationDetails';
import StationRow from './StationRow';
import TripView, { type TripState } from './TripView';

const readRoute = () => { const [view = '', id = ''] = location.hash.replace(/^#\/?/, '').split('/'); return { view, id }; };
const go = (path: string) => { location.hash = '#/' + path; };
const WIDE = '(min-width: 860px)';

export default function App() {
  const [route, setRoute] = useState(readRoute);
  const [size, setSize] = useState({ h: innerHeight, phone: !matchMedia(WIDE).matches });
  const [stations, setStations] = useState<Station[]>([]);
  const [loadState, setLoadState] = useState<'loading' | 'ready' | string>('loading');
  const [live, setLive] = useState<LiveMap>({});
  const [liveDown, setLiveDown] = useState(false);
  const [car, setCar] = useState<Car | null>(loadCar);
  const [filters, setFilters] = useState<Filters>(NO_FILTERS);
  const [center, setCenter] = useState<Spot | null>(null);
  const [notice, setNotice] = useState('');
  const [focus, setFocus] = useState<Focus | null>(SRI_LANKA);
  const [snap, setSnap] = useState<Snap>('half');
  const [bounds, setBounds] = useState<{ west: number; east: number; south: number; north: number } | null>(null);
  const [trip, setTripState] = useState<TripState>({ from: null, to: null, extra: 10, trip: null, busy: false, error: '' });
  const planning = useRef(0);

  useEffect(() => {
    const onHash = () => setRoute(readRoute());
    const onSize = () => setSize({ h: innerHeight, phone: !matchMedia(WIDE).matches });
    addEventListener('hashchange', onHash); addEventListener('resize', onSize);
    return () => { removeEventListener('hashchange', onHash); removeEventListener('resize', onSize); };
  }, []);
  const load = useCallback(() => {
    setLoadState('loading');
    api<{ stations: Station[] }>('/stations').then(d => { setStations(d.stations); setLoadState('ready'); }, e => setLoadState(e.message));
  }, []);
  useEffect(load, [load]);
  useEffect(() => {
    const refresh = () => {
      if (document.hidden) return;
      api<LiveMap>('/live').then(l => { setLive(l); setLiveDown(false); }, () => { setLiveDown(true); setLive(l => ({ ...l })); }); // the copy redraws, so expired readings disappear
    };
    refresh();
    const t = setInterval(refresh, 60000);
    document.addEventListener('visibilitychange', refresh);
    return () => { clearInterval(t); document.removeEventListener('visibilitychange', refresh); };
  }, []);

  const byId = useMemo(() => new Map(stations.map(s => [s.id, s])), [stations]);
  const { list, hidden } = useMemo(() => filterStations(stations, filters, car, live), [stations, filters, car, live]);
  const { view } = route;
  const selected = view === 'station' ? byId.get(route.id) ?? null : null;
  const spot = view === 'spot' ? (([lat = NaN, lng = NaN]) => (Number.isFinite(lat) && Number.isFinite(lng) ? { lat, lng } : null))(route.id.split(',').map(Number)) : null;
  const onTrip = view === 'trip' || (!!trip.trip && !!selected && trip.trip.stops.some(x => x.id === selected.id));
  const tall = view === 'trip' || view === 'car' || view === 'filters';
  const onMap = useMemo(() => {
    if (!onTrip || !trip.trip) return list;
    const ids = new Set(trip.trip.stops.map(x => x.id));
    return list.filter(s => ids.has(s.id));
  }, [list, onTrip, trip.trip]);

  const shown = useRef({ snap, size, tall });
  shown.current = { snap, size, tall };
  const padding = useCallback(() => {
    const { snap, size, tall } = shown.current;
    if (!size.phone) return { top: 50, bottom: 50, left: 450, right: 60 };
    const top = tall ? 40 : 150;
    const bottom = TABS + sheetHeight(snap === 'full' ? 'half' : snap, size.h, tall) + 30;
    return { top, bottom: Math.max(TABS, Math.min(bottom, size.h - top - 60)), left: 36, right: 36 };
  }, []);

  // Each screen opens at a useful height on phones.
  useEffect(() => { setSnap(view === 'car' || view === 'filters' || (view === 'trip' && !trip.trip) ? 'full' : 'half'); setNotice(''); }, [view, route.id]);
  useEffect(() => {
    if (selected) setFocus({ points: [[selected.lng, selected.lat]], maxZoom: 14.5 });
  }, [selected]);

  function near(p: Spot) {
    setCenter(p); setNotice(''); setSnap('half');
    const close = filterStations(stations, filters, car, live).list.map(s => ({ s, d: km(p, s) })).sort((a, b) => a.d - b.d).slice(0, 6);
    setFocus({ points: [[p.lng, p.lat], ...close.map(({ s }): [number, number] => [s.lng, s.lat])], maxZoom: 14 });
    if (view !== '') go('');
  }
  const setTrip = (t: Partial<TripState>) => { planning.current++; setTripState(o => ({ ...o, busy: false, ...t })); };
  async function plan() {
    const { from, to, extra } = trip;
    if (!from || !to) { setTrip({ error: from ? 'Choose where you are going from the list.' : 'Choose where you start from the list.' }); return; }
    const n = ++planning.current;
    setTripState(o => ({ ...o, busy: true, error: '', trip: null }));
    try {
      const at = (p: Spot) => ({ lat: p.lat, lng: p.lng });
      const t = await api<Trip>('/trip', { from: at(from), to: at(to), maxExtraMinutes: extra });
      if (n !== planning.current) return;
      setTripState(o => ({ ...o, busy: false, trip: t }));
      setSnap('half');
      setFocus({ points: t.line, maxZoom: 14 });
    } catch (e) {
      if (n === planning.current) setTripState(o => ({ ...o, busy: false, error: (e as Error).message }));
    }
  }
  const tripEnd = (k: 'from' | 'to', p: Spot) => { setTrip({ [k]: p, trip: null, error: '' }); go('trip'); };
  const back = () => (history.length > 1 ? history.back() : go(''));

  const area = useMemo(() => {
    if (center) return list.map(s => ({ s, d: km(center, s) })).sort((a, b) => a.d - b.d).slice(0, 30);
    if (!bounds) return [];
    const mid = { lat: (bounds.north + bounds.south) / 2, lng: (bounds.east + bounds.west) / 2 };
    return list.filter(s => s.lat <= bounds.north && s.lat >= bounds.south && s.lng >= bounds.west && s.lng <= bounds.east)
      .map(s => ({ s, d: km(mid, s) })).sort((a, b) => a.d - b.d);
  }, [list, center, bounds]);
  const liveCount = Object.keys(live).filter(id => statusOf(live, id) !== 'UNKNOWN').length;
  const n = filterCount(filters);

  const head = selected ? <h1>{selected.name}</h1>
    : view === 'spot' && spot ? <h1>Chosen point</h1>
    : view === 'trip' ? <h1>Plan a trip <em className="badge">Testing</em></h1>
    : view === 'car' ? <h1>My car</h1>
    : view === 'filters' ? <h1>Filters</h1>
    : <h1 aria-live="polite">{loadState === 'loading' ? 'Loading chargers…' : loadState !== 'ready' ? 'Chargers could not be loaded'
      : center ? `Nearest to ${center.name}` : `${area.length} charger${area.length === 1 ? '' : 's'} in this area`}</h1>;

  return (
    <div className="app">
      <MapView stations={onMap} live={live} car={car} selected={selected} center={view === '' || view === 'station' ? center : spot ? { name: '', ...spot } : null}
        line={onTrip && trip.trip ? trip.trip.line : null} ends={onTrip ? [trip.from, trip.to] : [null, null]} focus={focus} padding={padding}
        onSelect={id => go('station/' + id)} onView={setBounds}
        onEmpty={() => { if (view === 'station' || view === 'spot') back(); else if (size.phone && view === '') setSnap('peek'); }}
        onHold={(lat, lng) => go(`spot/${lat.toFixed(6)},${lng.toFixed(6)}`)} />
      <div className="side">
        <header className="brand"><img src="/logo.webp" alt="PlanMyEvTrip" width="760" height="195" /></header>
        <nav className="tabs" aria-label="Main">
          {([['', 'Find', 'bolt'], ['trip', 'Trip', 'route'], ['car', 'My car', 'car']] as const).map(([v, text, icon]) => (
            <a key={v} href={'#/' + v} aria-current={view === v || (v === '' && ['station', 'spot', 'filters'].includes(view)) ? 'page' : undefined}><Icon name={icon} /><span>{text}</span>{v === 'trip' && <em className="badge">Testing</em>}</a>))}
        </nav>
        {!tall && <div className="searchbar">
          <SpotInput big label="Find chargers near…" value={center?.name ?? ''} stations={stations} onSpot={near} onStation={s => go('station/' + s.id)} onClear={() => setCenter(null)}>
            <button type="button" className="plain" aria-label="Chargers near me" onClick={() => { setNotice('Finding your location…'); locate().then(near, e => setNotice(e.message)); }}><Icon name="here" /></button>
          </SpotInput>
          <div className="chips">
            <a className={'chip' + (car ? ' on' : '')} href="#/car"><Icon name="car" />{car ? `Fits my ${car.name}` : 'Choose my car'}</a>
            <button type="button" className={'chip' + (filters.availableOnly ? ' on' : '')} aria-pressed={filters.availableOnly} onClick={() => setFilters({ ...filters, availableOnly: !filters.availableOnly })}>Available now</button>
            <button type="button" className={'chip' + (filters.current === 'DC' ? ' on' : '')} aria-pressed={filters.current === 'DC'} onClick={() => setFilters({ ...filters, current: filters.current === 'DC' ? '' : 'DC' })}>Fast</button>
            <a className={'chip' + (n ? ' on' : '')} href="#/filters"><Icon name="filter" />Filters{n ? ` (${n})` : ''}</a>
          </div>
        </div>}
        <Sheet snap={snap} setSnap={setSnap} vh={size.h} tall={tall} phone={size.phone} viewKey={view + route.id + (center?.name ?? '')}
          head={<>{(view === 'station' || view === 'spot' || view === 'filters') && <button type="button" className="plain" aria-label="Back" onClick={back}><Icon name="back" /></button>}{head}</>}>
          {loadState !== 'ready' && loadState !== 'loading' && view !== 'car' ? <div className="form"><p className="error" role="alert">{loadState}</p><button type="button" className="btn main" onClick={load}>Try again</button></div>
          : view === 'station' ? (selected ? <StationDetails key={selected.id} s={selected} live={live} car={car} onCar={() => go('car')} onTrip={tripEnd} /> : loadState === 'ready' && <p className="pad">This charger is no longer in the list.</p>)
          : view === 'spot' && spot ? <div className="form">
              <div className="acts"><button type="button" className="btn main" onClick={() => near({ name: 'chosen point', ...spot })}>Chargers near here</button></div>
              <div className="acts"><button type="button" className="btn" onClick={() => tripEnd('from', { name: route.id, ...spot })}>Start a trip here</button><button type="button" className="btn" onClick={() => tripEnd('to', { name: route.id, ...spot })}>Plan a trip to here</button></div>
              <h3>Add a missing charger</h3><p className="muted">Fill in the brand and name, then paste this line into data/manual-stations.csv:</p>
              <code>BRAND,NAME,{spot.lat},{spot.lng},,{new Date().toLocaleDateString('en-CA')},</code></div>
          : view === 'trip' ? <TripView t={trip} set={setTrip} plan={plan} stations={stations} matching={list} live={live} car={car} onOpen={id => go('station/' + id)}
              onLocate={() => locate().then(p => setTrip({ from: p, trip: null, error: '' }), e => setTrip({ error: e.message }))} />
          : view === 'car' ? <CarView car={car} onSave={c => { setCar(c); saveCar(c); if (c) go(''); }} />
          : view === 'filters' ? <FiltersView f={filters} set={setFilters} all={stations} car={car} count={list.length} hidden={hidden} onDone={() => go('')} />
          : <div className="find">
              {notice && <p className="pad" role="status">{notice}</p>}
              <p className="pad muted">{center ? 'Straight-line distances. ' : ''}{liveCount ? `Live status covers ${liveCount} VOLT Charge locations. Other brands do not share it.` : liveDown || Object.keys(live).length ? 'Live status is not reachable right now.' : ''}</p>
              <ul className="rows">{area.slice(0, 30).map(({ s, d }) => <StationRow key={s.id} s={s} live={live} car={car} lead={center ? kmText(d) : ''} onOpen={() => go('station/' + s.id)} />)}</ul>
              {area.length > 30 && <p className="pad muted">Showing 30. Zoom in or search for a town to see the rest.</p>}
              {loadState === 'ready' && !area.length && <div className="pad"><p>No charger here matches.</p>
                <button type="button" className="btn" onClick={() => { setFilters(NO_FILTERS); setCenter(null); setFocus({ ...SRI_LANKA }); }}>Clear filters and show all of Sri Lanka</button></div>}
              {hidden > 0 && <p className="pad muted">{hidden} more places are left out because their type or power is not known.</p>}
              {center && <p className="pad"><button type="button" className="btn" onClick={() => { setCenter(null); setFocus({ ...SRI_LANKA }); }}>Show all of Sri Lanka</button></p>}
            </div>}
        </Sheet>
      </div>
    </div>
  );
}
