import { useState } from 'react';
import Icon from './Icon';
import { Loader } from './Logo';
import { MapChoice, Share } from './MapActions';
import { ageText, api, brandOf, track, directionsUrl, placeUrl, loadMapApp, fitOf, STATUS, statusOf, type Car, type LiveMap, type ReportSummary, type Spot, type Station } from './lib';
import Reports from './Reports';
import { Reported, Status } from './StationRow';

type Nearby = { group: string; name: string; kind: string; metres: number; lat: number; lng: number; openingHours: string };
const LEVELS: Record<string, string> = {
  Verified: 'You checked this location yourself.',
  'Confirmed by sources': 'Two or more sources agree on this location.',
  Listed: 'Listed by one source.',
  'Needs check': 'Older or unconfirmed information. Check before you rely on it.',
};

export default function StationDetails({ s, live, report, car, onReport, onCar, onTrip }: {
  s: Station; live: LiveMap; report?: ReportSummary; onReport: () => void; car: Car | null; onCar: () => void; onTrip: (end: 'from' | 'to', p: Spot) => void;
}) {
  const [near, setNear] = useState<{ state: 'idle' | 'loading' | 'done'; list: Nearby[]; error: string }>({ state: 'idle', list: [], error: '' });
  const [app, setApp] = useState(loadMapApp);
  const st = statusOf(live, s.id), l = live[s.id], f = car?.plugs.length ? fitOf(s, car.plugs) : null;
  const spot = { name: s.name, lat: s.lat, lng: s.lng };
  const seen = new Set<string>();
  // Several sources can describe the same charger, so identical lines are shown once.
  const chargers = s.chargers.map(c => ({ c, now: l?.chargers.find(x => x.id === c.id && c.id) }))
    .filter(({ c, now }) => {
      const key = `${c.current}|${c.powerKw}|${c.plugs.join()}`;
      if (!now && (seen.has(key) || (!c.plugs.length && !c.powerKw))) return false;
      seen.add(key);
      return true;
    });
  async function load() {
    track('nearby', s.id);
    setNear({ state: 'loading', list: [], error: '' });
    try { setNear({ state: 'done', list: await api<Nearby[]>(`/stations/${s.id}/nearby`), error: '' }); }
    catch (e) { setNear({ state: 'idle', list: [], error: (e as Error).message }); }
  }
  return (
    <div className="details">
      <p className="muted">{brandOf(s)}{s.address && ` · ${s.address}`}</p>
      <p className="statusline"><Status value={st} report={report} />{(!st || st === 'UNKNOWN') && report ? <small> {report.people === 1 ? 'By 1 driver' : `By ${report.people} drivers`}, {ageText(report.at)}</small> : st && l?.checkedAt && <small> Checked at {new Date(l.checkedAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</small>}
        {!st && !report && <small> This brand does not share it</small>}</p>
      {st && st !== 'UNKNOWN' && report?.problem && <p className="statusline warn"><Reported r={report} /><small> {report.people === 1 ? 'By 1 driver' : `By ${report.people} drivers`}, {ageText(report.at)}</small></p>}
      <div className="acts">
        <a className="btn main" href={directionsUrl(s, app)} target="_blank" rel="noopener" onClick={() => track('directions', s.id)}><Icon name="arrow" />Directions</a>
        <button type="button" className="btn" onClick={load} disabled={near.state === 'loading'}>{near.state === 'loading' ? 'Looking…' : 'Places nearby'}</button>
        <Share name={s.name} detail={[s.operator, s.address].filter(Boolean).join(' · ')} point={s} app={app} id={s.id} />
        <button type="button" className="btn" onClick={() => document.getElementById('reports')?.scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' })}>Report</button>
      </div>
      <MapChoice app={app} onChange={setApp} />
      {near.state === 'loading' && <Loader text="Looking for food, toilets and shops…" />}
      {near.error && <p className="error" role="alert">{near.error}</p>}
      {f ? (
        <p className={'fitbox ' + f.fit}>{f.fit === 'yes' ? `Fits your ${car!.name} with ${f.plugs.join(' or ')}.` : f.fit === 'adapter' ? `${f.how} for your ${car!.name}.`
          : f.fit === 'unknown' ? 'The plug here is not known. Check before you drive.' : `Does not fit your ${car!.name}.`}</p>
      ) : <button type="button" className="fitbox ask" onClick={onCar}>Choose your car to see if this charger fits</button>}
      {near.state === 'done' && (
        <section className="near">
          <h3>Within 1 km</h3>
          {!near.list.length && <p>OpenStreetMap lists no food, shops or toilets here.</p>}
          {['Food', 'Toilets', 'Shops', 'Cash', 'Health', 'Stay', 'See'].map(g => {
            const list = near.list.filter(n => n.group === g);
            return list.length > 0 && (
              <div key={g}><h4>{g}</h4><ul>{list.map((n, i) => (
                <li key={i}><a href={placeUrl(n, app, n.name)} target="_blank" rel="noopener">{n.name || (n.kind === 'atm' ? 'Cash machine' : 'Public toilets')}</a> {n.metres} m
                  {n.openingHours && <small> Hours: {n.openingHours}</small>}</li>))}</ul></div>
            );
          })}
          {near.list.length > 0 && <p className="muted">Straight-line distances, from OpenStreetMap. Some places may be missing.</p>}
        </section>
      )}
      <h3>Chargers</h3>
      {!chargers.length && <p>{s.maxPowerKw ? `Up to ${s.maxPowerKw} kW. The plug is not known.` : 'Plug and power are not known.'}</p>}
      <ul className="chargers">{chargers.map(({ c, now }, i) => (
        <li key={i}><span><b>{c.plugs.join(', ') || 'Plug not known'}</b><small>{[c.current, c.powerKw ? `${c.powerKw} kW` : 'power not known'].filter(Boolean).join(' · ')}</small></span>
          {now && st && <span className={'status ' + (st === 'UNKNOWN' ? st : now.status)}>{STATUS[st === 'UNKNOWN' ? st : now.status] ?? STATUS.UNKNOWN}</span>}</li>))}</ul>
      <Reports id={s.id} onChange={onReport} />
      <p className="muted">{LEVELS[s.level] ?? s.level} Source: {s.sources.join(', ')}.</p>
      <div className="acts small"><button type="button" className="btn" onClick={() => onTrip('from', spot)}>Start a trip here</button><button type="button" className="btn" onClick={() => onTrip('to', spot)}>Plan a trip to here</button></div>
    </div>
  );
}
