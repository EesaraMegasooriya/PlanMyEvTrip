import { brandOf, fitOf, isFirm, powerText, reportText, STATUS, statusOf, type Car, type LiveMap, type ReportSummary, type Station } from './lib';

/** Without live status, what drivers reported takes its place. */
export function Status({ value, report }: { value: string | null; report?: ReportSummary }) {
  if (report && (!value || value === 'UNKNOWN')) return <Reported r={report} />;
  return <span className={'status ' + (value ?? 'NONE')}>{value ? STATUS[value] ?? STATUS.UNKNOWN : 'No live status'}</span>;
}
export const Reported = ({ r }: { r: ReportSummary }) => <span className={'status ' + (isFirm(r) ? 'FIRM' : r.problem ? 'MAYBE' : 'NONE')}>{reportText(r)}</span>;
export function FitLine({ s, car }: { s: Station; car: Car | null }) {
  if (!car?.plugs.length) return <small>{s.plugs.join(', ') || 'Plug not known'}</small>;
  const f = fitOf(s, car.plugs);
  return <small className={'fit ' + f.fit}>{f.fit === 'yes' ? `Fits your car: ${f.plugs.join(', ')}` : f.fit === 'adapter' ? f.how : f.fit === 'unknown' ? 'Plug not known. Check first' : 'Does not fit your car'}</small>;
}
export default function StationRow({ s, live, report, car, lead, onOpen }: { s: Station; live: LiveMap; report?: ReportSummary; car: Car | null; lead: string; onOpen: () => void }) {
  const st = statusOf(live, s.id);
  return (
    <li><button type="button" className="row" onClick={onOpen}>
      <span className="top"><b>{s.name}</b><Status value={st} report={report} /></span>
      {st && st !== 'UNKNOWN' && report?.problem && <Reported r={report} />}
      <small>{[lead, brandOf(s), powerText(s)].filter(Boolean).join(' · ')}</small>
      <FitLine s={s} car={car} />
    </button></li>
  );
}
