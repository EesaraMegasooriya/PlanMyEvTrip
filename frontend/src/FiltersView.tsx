import { brandOf, NO_FILTERS, type Car, type Filters, type Station } from './lib';

export default function FiltersView({ f, set, all, car, count, hidden, onDone }: {
  f: Filters; set: (f: Filters) => void; all: Station[]; car: Car | null; count: number; hidden: number; onDone: () => void;
}) {
  const brands = Object.entries(all.reduce<Record<string, number>>((n, s) => ({ ...n, [brandOf(s)]: (n[brandOf(s)] ?? 0) + 1 }), {})).sort((a, b) => b[1] - a[1]);
  const pick = <T extends string | number>(name: string, legend: string, value: T, options: [T, string][], change: (v: T) => void) => (
    <fieldset><legend>{legend}</legend><div className="segments">{options.map(([v, text]) => (
      <label key={text}><input type="radio" name={name} checked={value === v} onChange={() => change(v)} /><span>{text}</span></label>))}</div></fieldset>
  );
  return (
    <div className="form">
      {pick('type', 'Charger type', f.current, [['', 'Any'], ['DC', 'Fast (DC)'], ['AC', 'Normal (AC)']], current => set({ ...f, current }))}
      {pick('power', 'Power, at least', f.minKw, [[0, 'Any'], [22, '22 kW'], [40, '40 kW'], [60, '60 kW'], [100, '100 kW']], minKw => set({ ...f, minKw }))}
      {hidden > 0 && <p className="muted">{hidden} more places are left out because their type or power is not known.</p>}
      {!!car?.plugs.length && <label className="tick"><input type="checkbox" checked={f.showUnknownPlugs} onChange={e => set({ ...f, showUnknownPlugs: e.target.checked })} />
        <span><b>Include chargers with unknown plugs</b><small>They may not fit your car. They look faded on the map</small></span></label>}
      <label className="tick"><input type="checkbox" checked={f.hideReported} onChange={e => set({ ...f, hideReported: e.target.checked })} />
        <span><b>Hide chargers reported not working</b><small>Two or more drivers reported a problem</small></span></label>
      <fieldset><legend>Brands</legend>
        <button type="button" className="btn" onClick={() => set({ ...f, hiddenBrands: f.hiddenBrands.length ? [] : brands.map(b => b[0]) })}>{f.hiddenBrands.length ? 'Select all' : 'Clear all'}</button>
        <div className="brands">{brands.map(([b, n]) => <label key={b} className="tick"><input type="checkbox" checked={!f.hiddenBrands.includes(b)}
          onChange={e => set({ ...f, hiddenBrands: e.target.checked ? f.hiddenBrands.filter(x => x !== b) : [...f.hiddenBrands, b] })} /><span>{b}</span><i>{n}</i></label>)}</div>
      </fieldset>
      <div className="acts sticky"><button type="button" className="btn main" onClick={onDone}>Show {count} chargers</button>
        <button type="button" className="btn" onClick={() => set({ ...NO_FILTERS, availableOnly: f.availableOnly })}>Reset</button></div>
    </div>
  );
}
