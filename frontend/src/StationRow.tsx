import { brandOf, fitOf, powerText, STATUS, statusOf, type Car, type LiveMap, type Station } from './lib';

export function Status({ value }: { value: string | null }) {
  return <span className={'status ' + (value ?? 'NONE')}>{value ? STATUS[value] ?? STATUS.UNKNOWN : 'No live status'}</span>;
}
export function FitLine({ s, car }: { s: Station; car: Car | null }) {
  if (!car?.plugs.length) return <small>{s.plugs.join(', ') || 'Plug not known'}</small>;
  const f = fitOf(s, car.plugs);
  return <small className={'fit ' + f.fit}>{f.fit === 'yes' ? `Fits your car: ${f.plugs.join(', ')}` : f.fit === 'adapter' ? f.how : f.fit === 'unknown' ? 'Plug not known. Check first' : 'Does not fit your car'}</small>;
}
export default function StationRow({ s, live, car, lead, onOpen }: { s: Station; live: LiveMap; car: Car | null; lead: string; onOpen: () => void }) {
  return (
    <li><button type="button" className="row" onClick={onOpen}>
      <span className="top"><b>{s.name}</b><Status value={statusOf(live, s.id)} /></span>
      <small>{[lead, brandOf(s), powerText(s)].filter(Boolean).join(' · ')}</small>
      <FitLine s={s} car={car} />
    </button></li>
  );
}
