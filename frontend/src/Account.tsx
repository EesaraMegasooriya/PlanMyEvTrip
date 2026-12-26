import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { Credit } from './About';
import { Loader } from './Logo';
import { api, brandOf, type Station } from './lib';

export type Me = { username: string; owner: boolean; login: boolean };
type Person = { id: number; username: string; role: string; enabled: boolean; joined: boolean; lastSeen: string | null };
type Activity = { username: string; day: string; kind: string; item: string; times: number };
type Source = { name: string; mode: string; locations: number; live: { state: string; lastSuccess: string | null; lastError: string | null } | null };

export const SEEN = 'The owner can see when you use the app, how often you use each feature and which chargers you open. Your searches, trips and location are not recorded.';

function Front({ title, children }: { title: string; children: ReactNode }) {
  return <main className="front"><img src="/logo.webp" alt="PlanMyEvTrip" width="760" height="195" /><section><h1>{title}</h1>{children}</section><p className="credit"><Credit /></p></main>;
}

export function Login({ onDone }: { onDone: (m: Me) => void }) {
  const [username, setUsername] = useState(''), [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false), [error, setError] = useState('');
  async function send(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError('');
    try { onDone(await api<Me>('/auth/login', { username, password })); }
    catch (x) { setError((x as Error).message); setPassword(''); setBusy(false); }
  }
  return (
    <Front title="Sign in"><form className="form" onSubmit={send}>
      <label htmlFor="user">Username</label><input id="user" autoComplete="username" autoCapitalize="none" autoCorrect="off" spellCheck={false} required value={username} onChange={e => setUsername(e.target.value)} />
      <label htmlFor="pass">Password</label><input id="pass" type="password" autoComplete="current-password" required value={password} onChange={e => setPassword(e.target.value)} />
      {error && <p className="error" role="alert">{error}</p>}
      <div className="acts"><button className="btn main" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button></div>
      <p className="muted">No account, or forgot your password? Ask the owner for an invitation link.</p></form></Front>
  );
}

export function Invite({ token, onDone }: { token: string; onDone: (m: Me) => void }) {
  const [username, setUsername] = useState(''), [password, setPassword] = useState(''), [again, setAgain] = useState('');
  const [busy, setBusy] = useState(false), [error, setError] = useState('');
  useEffect(() => { api<{ username: string }>('/auth/invite', { token }).then(r => setUsername(r.username), e => setError(e.message)); }, [token]);
  async function send(e: FormEvent) {
    e.preventDefault();
    if (password !== again) { setError('The two passwords are different.'); return; }
    setBusy(true); setError('');
    try { const m = await api<Me>('/auth/accept', { token, password }); location.hash = '#/'; onDone(m); }
    catch (x) { setError((x as Error).message); setBusy(false); }
  }
  return (
    <Front title={username ? `Welcome, ${username}` : 'Invitation'}>
      {!username && !error && <Loader text="Checking your invitation…" />}
      {!username && error && <div className="form"><p className="error" role="alert">{error}</p><div className="acts"><a className="btn" href="#/">Go to sign in</a></div></div>}
      {username && <form className="form" onSubmit={send}>
        <p>Choose a password. Your username is <b>{username}</b>.</p>
        <input type="text" hidden readOnly autoComplete="username" value={username} />
        <label htmlFor="new">Password, at least 10 characters</label><input id="new" type="password" autoComplete="new-password" minLength={10} required value={password} onChange={e => setPassword(e.target.value)} />
        <label htmlFor="again">Password again</label><input id="again" type="password" autoComplete="new-password" required value={again} onChange={e => setAgain(e.target.value)} />
        {error && <p className="error" role="alert">{error}</p>}
        <div className="acts"><button className="btn main" disabled={busy}>{busy ? 'Saving…' : 'Save and open the map'}</button></div>
        <p className="muted">{SEEN}</p></form>}
    </Front>
  );
}

const KINDS: Record<string, string> = { visit: 'visits', search: 'place searches', 'near-me': '“near me” searches', open: 'chargers opened', directions: 'directions', share: 'shares', nearby: 'nearby lookups', trip: 'trips planned' };
const add = (m: Map<string, number>, k: string, n: number) => m.set(k, (m.get(k) ?? 0) + n);
const top = (m: Map<string, number>, n: number) => [...m].sort((a, b) => b[1] - a[1]).slice(0, n);

export function People({ stations }: { stations: Map<string, Station> }) {
  const [people, setPeople] = useState<Person[] | null>(null), [activity, setActivity] = useState<Activity[]>([]), [sources, setSources] = useState<Source[]>([]);
  const [name, setName] = useState(''), [error, setError] = useState(''), [link, setLink] = useState<{ username: string; url: string } | null>(null), [copied, setCopied] = useState(false);
  const load = useCallback(async () => {
    try {
      const [p, a, s] = await Promise.all([api<Person[]>('/admin/people'), api<Activity[]>('/admin/activity'), api<Source[]>('/admin/sources')]);
      setPeople(p); setActivity(a); setSources(s);
    } catch (e) { setError((e as Error).message); setPeople(p => p ?? []); }
  }, []);
  useEffect(() => { void load(); }, [load]);
  async function run(work: () => Promise<unknown>) {
    setError('');
    try { await work(); await load(); } catch (e) { setError((e as Error).message); }
  }
  const showLink = (username: string, token: string) => { setCopied(false); setLink({ username, url: `${location.origin}/#/invite/${token}` }); };
  if (!people) return <Loader text="Loading people and activity…" />;
  const opened = new Map<string, number>(), days = new Map<string, Set<string>>();
  for (const a of activity) {
    if (a.kind === 'open' && a.item) add(opened, a.item, a.times);
    days.set(a.day, (days.get(a.day) ?? new Set()).add(a.username));
  }
  return (
    <div className="form people">
      <form onSubmit={e => { e.preventDefault(); void run(async () => { const n = name.trim().toLowerCase(); const r = await api<{ token: string }>('/admin/people', { username: n }); showLink(n, r.token); setName(''); }); }}>
        <label htmlFor="invitee">Invite someone</label>
        <div className="inline"><input id="invitee" placeholder="Their username" autoCapitalize="none" autoComplete="off" spellCheck={false} required value={name} onChange={e => setName(e.target.value)} /><button className="btn main">Invite</button></div>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {link && <div className="testing" role="status"><p>Send this link to <b>{link.username}</b>. It works once, for 7 days. Anyone who has it can set the password.</p><code>{link.url}</code>
        <div className="acts"><button type="button" className="btn" onClick={() => navigator.clipboard?.writeText(link.url).then(() => setCopied(true), () => setError('Copying did not work. Select the link instead.'))}>{copied ? 'Copied' : 'Copy link'}</button><button type="button" className="btn" onClick={() => setLink(null)}>Done</button></div></div>}
      <h3>People</h3>
      <ul>{people.map(p => {
        const mine = activity.filter(a => a.username === p.username), kinds = new Map<string, number>(), seen = new Map<string, number>();
        mine.forEach(a => { add(kinds, a.kind, a.times); if (a.kind === 'open' && a.item) add(seen, a.item, a.times); });
        return <li key={p.id} className="person"><details><summary><b>{p.username}</b>{p.role === 'OWNER' && <em className="badge">Owner</em>}{!p.enabled && <em className="badge">Blocked</em>}
          <small>{!p.joined ? 'Has not joined yet' : p.lastSeen ? `Last seen ${new Date(p.lastSeen).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })}` : 'No activity yet'}</small></summary>
          <p>{kinds.size ? `Last 30 days: ${top(kinds, 9).map(([k, n]) => `${n} ${KINDS[k] ?? k}`).join(', ')}.` : 'Nothing in the last 30 days.'}</p>
          {seen.size > 0 && <p className="muted">Chargers opened most: {top(seen, 5).map(([id, n]) => `${stations.get(id)?.name ?? 'removed charger'} (${n})`).join(', ')}.</p>}
          <div className="acts small">
            <button type="button" className="btn" onClick={() => run(async () => showLink(p.username, (await api<{ token: string }>(`/admin/people/${p.id}/invite`, {})).token))}>{p.joined ? 'New password link' : 'New invitation link'}</button>
            {p.role !== 'OWNER' && <><button type="button" className="btn" onClick={() => run(() => api(`/admin/people/${p.id}/${p.enabled ? 'block' : 'allow'}`, {}))}>{p.enabled ? 'Block' : 'Unblock'}</button>
              <button type="button" className="btn" onClick={() => { if (confirm(`Remove ${p.username} and their activity? This cannot be undone.`)) void run(() => api(`/admin/people/${p.id}`, undefined, 'DELETE')); }}>Remove</button></>}
          </div></details></li>;
      })}</ul>
      <h3>Last 30 days</h3>
      {!days.size && <p className="muted">No activity yet.</p>}
      <ul className="chargers">{[...days].slice(0, 14).map(([d, who]) => <li key={d}><span>{new Date(d + 'T12:00').toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' })}</span><span>{who.size} {who.size === 1 ? 'person' : 'people'}</span></li>)}</ul>
      {opened.size > 0 && <><h3>Chargers opened most</h3><ul className="chargers">{top(opened, 10).map(([id, n]) => { const s = stations.get(id); return <li key={id}><span>{s?.name ?? 'Removed charger'}<small>{s ? brandOf(s) : ''}</small></span><span>{n}</span></li>; })}</ul></>}
      <h3>Live sources</h3>
      <ul className="chargers">{sources.filter(s => s.live).map(s => <li key={s.name}><span>{s.name}<small>{s.live!.lastError ?? `${s.locations} locations`}</small></span><span>{({ OK: 'Working', IDLE: 'Waiting', FAILING: 'Failing', REFUSED: 'Refused' })[s.live!.state] ?? s.live!.state}</span></li>)}</ul>
      <p className="muted">People are told that you can see this. Activity is deleted after 90 days.</p>
    </div>
  );
}
