import Icon from './Icon';
import { Loader } from './Logo';
import { avoid, extraText, fitOf, kmText, longestGap, statusOf, type Car, type LiveMap, type ReportMap, type Spot, type Station, type Trip } from './lib';
import SpotInput from './SpotInput';
import StationRow from './StationRow';

export type TripState = { from: Spot | null; to: Spot | null; extra: number; trip: Trip | null; busy: boolean; error: string };

export default function TripView({ t, set, plan, stations, matching, live, reports, car, onOpen, onLocate }: {
  t: TripState; set: (t: Partial<TripState>) => void; plan: () => void; stations: Station[]; matching: Station[]; live: LiveMap; reports: ReportMap; car: Car | null;
  onOpen: (id: string) => void; onLocate: () => void;
}) {
  const ok = new Map(matching.map(s => [s.id, s]));
  const stops = t.trip?.stops.flatMap(x => { const s = ok.get(x.id); return s ? [{ x, s }] : []; }) ?? [];
  // Only chargers that surely fit and are not offline or reported broken count towards the gap.
  const sure = stops.filter(({ s }) => !['INOPERATIVE', 'OUTOFORDER'].includes(statusOf(live, s.id) ?? '') && !avoid(reports, live, s.id) && (!car?.plugs.length || fitOf(s, car.plugs).fit === 'yes'));
  const g = t.trip && longestGap(sure.map(({ x }) => x.alongKm), t.trip.km);
  const m = t.trip ? Math.round(t.trip.minutes) : 0;
  const end = (k: 'from' | 'to', label: string, extra?: React.ReactNode) => (
    <SpotInput label={label} value={t[k]?.name ?? ''} stations={stations} onSpot={p => set({ [k]: p, trip: null, error: '' })}
      onStation={s => set({ [k]: { name: s.name, lat: s.lat, lng: s.lng }, trip: null, error: '' })} onClear={() => set({ [k]: null, trip: null })}>{extra}</SpotInput>
  );
  return (
    <div className="form">
      <p className="testing">This feature is still being tested. Check the route in your maps app before you drive.</p>
      {t.trip ? (
        <div className="tripends"><p><b>{t.from?.name}</b> to <b>{t.to?.name}</b></p><button type="button" className="btn" onClick={() => set({ trip: null })}>Change</button></div>
      ) : <>
      {end('from', 'From', <button type="button" className="locate" aria-label="Use my location" onClick={onLocate}><Icon name="here" />My location</button>)}
      {end('to', 'To')}
      <label htmlFor="extra">Extra driving to reach a charger, at most</label>
      <select id="extra" value={t.extra} onChange={e => set({ extra: Number(e.target.value), trip: null })}>{[5, 10, 20].map(n => <option key={n} value={n}>{n} minutes</option>)}</select>
      <div className="acts"><button type="button" className="btn main" onClick={plan} disabled={t.busy}>{t.busy ? 'Finding chargers…' : 'Find chargers on the way'}</button></div>
      </>}
      {t.busy && <Loader text="Finding your route and the chargers on the way. This can take up to half a minute." />}
      {t.error && <p className="error" role="alert">{t.error}</p>}
      {t.trip && g && <>
        <p className="tripline" role="status"><b>{kmText(t.trip.km)}, {m >= 60 ? `${Math.floor(m / 60)} h ` : ''}{m % 60} min</b> without traffic</p>
        <p className={car?.rangeKm && g.gap > car.rangeKm ? 'error' : 'muted'}>
          {sure.length ? `Longest stretch without a charger${car?.plugs.length ? ' that fits your car' : ''}: about ${Math.round(g.gap)} km, starting ${Math.round(g.from)} km into the trip.`
            : `No charger${car?.plugs.length ? ' that is known to fit your car' : ''} was found on the way.`}
          {car?.rangeKm && g.gap > car.rangeKm ? ` That is more than your ${car.rangeKm} km range.` : ''}
          {!car?.plugs.length && ' Choose your car to count only chargers that fit.'}</p>
        <ul className="rows">{stops.map(({ x, s }) => <StationRow key={s.id} s={s} live={live} report={reports[s.id]} car={car} onOpen={() => onOpen(s.id)}
          lead={`${Math.round(x.alongKm)} km in · ${extraText(x)}${x.checkAccess ? ' · check the entrance' : ''}`} />)}</ul>
      </>}
      <p className="muted">Your start and destination are sent to the FOSSGIS route server, and places you type to Photon. Routes by OSRM, © OpenStreetMap contributors. <a href="https://www.openstreetmap.org/fixthemap" target="_blank" rel="noopener">Fix the map</a></p>
    </div>
  );
}
