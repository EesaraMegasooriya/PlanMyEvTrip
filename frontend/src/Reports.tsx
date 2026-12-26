import { useEffect, useRef, useState } from 'react';
import Icon from './Icon';
import { ageText, api, deviceId, REPORT_KINDS, type DriverReport, type ReportKind, type Station } from './lib';

const label = (k: ReportKind) => REPORT_KINDS.find(x => x.id === k)?.name ?? k;
export const KindLabel = ({ kind }: { kind: ReportKind }) => <b className={'kind ' + kind}>{label(kind)}</b>;

/** What drivers found at one charger. Anyone can add to it, so it is always shown as their word, never as live status. */
export default function Reports({ id, onChange }: { id: string; onChange: () => void }) {
  const [list, setList] = useState<DriverReport[] | null>(null);
  const [kind, setKind] = useState<ReportKind | ''>(''), [note, setNote] = useState('');
  const [busy, setBusy] = useState(false), [error, setError] = useState(''), [done, setDone] = useState('');
  const [flagged, setFlagged] = useState<number[]>([]);
  const here = useRef(true);
  const path = `/stations/${id}/reports`;
  const mine = (create = false): Record<string, string> => { const d = deviceId(create); return d ? { 'X-Device': d } : {}; };
  const load = () => api<DriverReport[]>(path, undefined, 'GET', mine()).then(l => { if (here.current) { setList(l); setError(''); } }, e => { if (here.current) setError(e.message); });
  useEffect(() => { here.current = true; load(); return () => { here.current = false; }; }, []);

  async function run(work: () => Promise<void>) {
    setBusy(true); setError(''); setDone('');
    try { await work(); } catch (e) { setError((e as Error).message); }
    setBusy(false);
  }
  const send = () => run(async () => {
    setList(await api<DriverReport[]>(path, { kind, note }, 'POST', mine(true)));
    setKind(''); setNote(''); setDone('Thank you. Other drivers can see your report now.');
    onChange();
  });
  const remove = (r: DriverReport) => run(async () => { await api(`/reports/${r.id}`, undefined, 'DELETE', mine(true)); await load(); setDone('Your report was deleted.'); onChange(); });
  const flag = (r: DriverReport) => run(async () => { await api(`/reports/${r.id}/flag`, {}); setFlagged(f => [...f, r.id]); await load(); onChange(); });

  return (
    <section className="reports" id="reports">
      <h3>Reports from drivers</h3>
      <fieldset disabled={busy}><legend>Were you here? Tell others what you found</legend>
        <div className="segments">{REPORT_KINDS.map(k => <label key={k.id}><input type="radio" name="report" checked={kind === k.id} onChange={() => { setKind(k.id); setDone(''); setError(''); }} /><span>{k.name}</span></label>)}</div>
      </fieldset>
      {kind && <div>
        <label htmlFor="note">{kind === 'TIP' ? 'Your tip' : 'Add a note (optional)'}</label>
        <textarea id="note" rows={3} maxLength={200} value={note} onChange={e => setNote(e.target.value)} placeholder={REPORT_KINDS.find(k => k.id === kind)!.hint} />
        <p className="muted">Everyone can read this. Please be honest and leave out names, phone numbers and links.</p>
        <div className="acts"><button type="button" className="btn main" disabled={busy || (kind === 'TIP' && note.trim().length < 3)} onClick={send}>{busy ? 'Sending…' : 'Send report'}</button>
          <button type="button" className="btn" disabled={busy} onClick={() => { setKind(''); setNote(''); setError(''); }}>Cancel</button></div>
      </div>}
      {error && <p className="error" role="alert">{error}</p>}
      {done && <p className="done" role="status">{done}</p>}
      {list && !list.length && <p className="muted">No reports yet.</p>}
      {list && list.length > 0 && <ul>{list.map(r => (
        <li key={r.id}><p><KindLabel kind={r.kind} /> <small>{ageText(r.at)}{r.mine && ' · your report'}</small></p>
          {r.note && <p className="note">{r.note}</p>}
          {r.mine ? <button type="button" className="textlink" disabled={busy} onClick={() => remove(r)}>Delete my report</button>
            : r.note && (flagged.includes(r.id) ? <small>Thank you. This note will be checked.</small>
              : <button type="button" className="textlink" disabled={busy} onClick={() => flag(r)}>This note is rude or false</button>)}</li>))}</ul>}
      {list && list.length > 0 && <p className="muted">Written by drivers and not checked. Things may have changed since.</p>}
    </section>
  );
}

type ToReview = { id: number; stationId: string; kind: ReportKind; note: string; at: string; flags: number; shown: 'YES' | 'KEPT' | 'NO' };

/** The owner's private page. The key comes from the link and is checked by the server on every request. */
export function Moderate({ access, stations, onChange }: { access: string; stations: Map<string, Station>; onChange: () => void }) {
  const [list, setList] = useState<ToReview[] | null>(null), [error, setError] = useState(''), [busy, setBusy] = useState(false);
  const key = { 'X-Moderator': access };
  const get = (work: Promise<ToReview[]>) => { setBusy(true); setError(''); return work.then(setList, e => setError(e.message)).finally(() => setBusy(false)); };
  useEffect(() => { get(api<ToReview[]>('/moderate', undefined, 'GET', key)); }, [access]);
  const decide = (r: ToReview, action: 'hide' | 'show') => get(api<ToReview[]>(`/moderate/${r.id}/${action}`, {}, 'POST', key)).then(onChange);
  return (
    <div className="form reports">
      <p className="muted">Keep this link private. Anyone who has it can remove reports.</p>
      {error && <p className="error" role="alert">{error}</p>}
      {list && !list.length && <p>No reports yet.</p>}
      {list && <ul>{list.map(r => {
        const hidden = r.shown === 'NO' ? 'Removed by you' : r.shown === 'YES' && r.flags >= 3 ? 'Hidden until you decide' : '';
        return <li key={r.id}><p><KindLabel kind={r.kind} /> <small>{ageText(r.at)}{r.flags > 0 && ` · ${r.flags} ${r.flags === 1 ? 'person says' : 'people say'} it is rude or false`}{hidden && ` · ${hidden}`}</small></p>
          <p><a href={'#/station/' + r.stationId}>{stations.get(r.stationId)?.name ?? 'Charger no longer listed'}</a></p>
          {r.note && <p className="note">{r.note}</p>}
          <div className="acts small">
            {r.shown !== 'NO' && <button type="button" className="btn" disabled={busy} onClick={() => decide(r, 'hide')}><Icon name="close" />Remove</button>}
            {(r.shown === 'NO' || (r.shown === 'YES' && r.flags > 0)) && <button type="button" className="btn" disabled={busy} onClick={() => decide(r, 'show')}>{r.shown === 'NO' ? 'Put back' : 'Keep it'}</button>}
          </div></li>;
      })}</ul>}
    </div>
  );
}
