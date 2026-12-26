import { useId, useRef, useState } from 'react';
import Icon from './Icon';
import { Loader } from './Logo';
import type { Spot, Station } from './lib';
import { usePlaces } from './usePlaces';

type Props = {
  label: string; value: string; stations: Station[]; big?: boolean;
  onSpot: (s: Spot) => void; onStation: (s: Station) => void; onClear: () => void; onFocus?: () => void; children?: React.ReactNode;
};

/** A search box that suggests places and chargers. */
export default function SpotInput({ label, value, stations, big, onSpot, onStation, onClear, onFocus, children }: Props) {
  const [text, setText] = useState<string | null>(null); // null: show the chosen value
  const [open, setOpen] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const box = useRef<HTMLDivElement>(null);
  const id = useId();
  const typed = text ?? '';
  const { places, error, searching } = usePlaces(typed);
  const q = typed.trim().toLowerCase();
  const chargers = q.length < 2 ? [] : stations.filter(s => `${s.name} ${s.operator}`.toLowerCase().includes(q))
    .sort((a, b) => Number(b.name.toLowerCase().startsWith(q)) - Number(a.name.toLowerCase().startsWith(q))).slice(0, 5);
  const done = () => { setText(null); setOpen(false); input.current?.blur(); };
  const first = places[0] ? () => { onSpot(places[0]!); done(); } : chargers[0] ? () => { onStation(chargers[0]!); done(); } : null;
  const show = open && q.length >= 2;
  return (
    <div className={'spot' + (big ? ' big' : '')} ref={box}
      onBlur={e => { if (!box.current?.contains(e.relatedTarget as Node)) setOpen(false); }}
      onKeyDown={e => { if (e.key === 'Escape') { setOpen(false); input.current?.blur(); } }}>
      {!big && <label htmlFor={id}>{label}</label>}
      <div className="field">
        {big && <><img className="mark" src="/icon.png" alt="" width="32" height="32" /><Icon name="search" /></>}
        <input ref={input} id={id} type="text" inputMode="search" enterKeyHint="search" autoComplete="off" placeholder={big ? label : 'Town, place or charger'}
          aria-label={label} value={text ?? value} onFocus={() => { setOpen(true); onFocus?.(); }}
          onChange={e => { setText(e.target.value); setOpen(true); if (value) onClear(); }}
          onKeyDown={e => { if (e.key === 'Enter') first?.(); }} />
        {(text || value) && <button type="button" className="plain" aria-label="Clear" onClick={() => { setText(null); onClear(); input.current?.focus(); }}><Icon name="close" /></button>}
        {children}
      </div>
      {show && (
        <div className="suggest">
          {searching && <Loader small text="Searching…" />}
          {places.length > 0 && <h2>{big ? 'Chargers near' : 'Places'}</h2>}
          {places.map((p, i) => <button type="button" key={i} onClick={() => { onSpot(p); done(); }}>{p.name}<small>{p.area}</small></button>)}
          {chargers.length > 0 && <h2>{big ? 'Chargers by name' : 'Chargers'}</h2>}
          {chargers.map(s => <button type="button" key={s.id} onClick={() => { onStation(s); done(); }}>{s.name}<small>{s.operator || 'Unknown brand'}</small></button>)}
          {error && <p>{error}</p>}
          {!searching && !error && !places.length && !chargers.length && q.length >= 3 && <p>Nothing found. Check the spelling or try a nearby town.</p>}
        </div>
      )}
    </div>
  );
}
