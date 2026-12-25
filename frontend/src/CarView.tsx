import { useState } from 'react';
import { PLUGS, type Car } from './lib';
import vehicles from './vehicles.json';

const OTHER = 'other';
export default function CarView({ car, onSave }: { car: Car | null; onSave: (c: Car | null) => void }) {
  const [id, setId] = useState(car?.id ?? '');
  const [plugs, setPlugs] = useState<string[]>(car?.plugs ?? []);
  const [range, setRange] = useState(car?.rangeKm ? String(car.rangeKm) : '');
  const [error, setError] = useState('');
  const v = vehicles.find(x => x.id === id);
  const makes = [...new Set(vehicles.map(x => x.make))].sort();
  const label = (x: (typeof vehicles)[number]) => x.model + (x.market ? ` (${x.market})` : '');
  function save() {
    const r = range.trim() ? Number(range) : null;
    if (!plugs.length) { setError('Choose at least one socket.'); return; }
    if (r !== null && !(r >= 20 && r <= 1000)) { setError('Enter a range between 20 and 1000 km, or leave it empty.'); return; }
    onSave({ id, name: v ? `${v.make} ${v.model.split(/,| \(/)[0]}` : 'car', plugs, rangeKm: r });
  }
  return (
    <form className="form" onSubmit={e => { e.preventDefault(); save(); }}>
      <label htmlFor="model">Your car</label>
      <select id="model" value={id} onChange={e => { setId(e.target.value); setError(''); setPlugs(vehicles.find(x => x.id === e.target.value)?.plugs ?? []); }}>
        <option value="" disabled>Choose a model</option>
        {makes.map(m => <optgroup key={m} label={m}>{vehicles.filter(x => x.make === m).map(x => <option key={x.id} value={x.id}>{m} {label(x)}</option>)}</optgroup>)}
        <option value={OTHER}>My car is not listed</option>
      </select>
      {id && <>
        <fieldset><legend>Charging sockets on your car</legend>
          <p className="muted">{v?.plugs.length ? 'Filled in for this model. Imports can differ, so compare with the sockets on your car.' : v ? `${v.note} Choose what you see on your car.` : 'Choose what you see behind the charging flap.'}</p>
          {PLUGS.map(p => <label key={p.id} className="tick"><input type="checkbox" checked={plugs.includes(p.id)}
            onChange={e => { setError(''); setPlugs(e.target.checked ? [...plugs, p.id] : plugs.filter(x => x !== p.id)); }} /><span><b>{p.id}</b><small>{p.use}</small></span></label>)}
        </fieldset>
        {v?.plugs.length ? <p className="muted">{v.note} Sockets from: <a href={v.url} target="_blank" rel="noopener">{v.source}</a>.</p> : null}
        <label htmlFor="range">Range on a full charge, in km (optional)</label>
        <input id="range" type="text" inputMode="numeric" value={range} onChange={e => setRange(e.target.value.replace(/\D/g, ''))} placeholder="For example 220" />
        <p className="muted">Use what your car really gets. The trip planner uses it to warn you about long gaps.</p>
      </>}
      {error && <p className="error" role="alert">{error}</p>}
      <div className="acts"><button className="btn main" disabled={!id}>Save my car</button>
        {car && <button type="button" className="btn" onClick={() => { setId(''); setPlugs([]); setRange(''); onSave(null); }}>Remove</button>}</div>
      <p className="muted">Your car is saved only in this browser.</p>
    </form>
  );
}
