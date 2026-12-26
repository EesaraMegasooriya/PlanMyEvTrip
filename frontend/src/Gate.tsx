import { useEffect, useState } from 'react';
import { Invite, Login, type Me } from './Account';
import App from './App';
import { Splash } from './Logo';
import { api, tracking } from './lib';

/** Decides between the invitation, the sign-in screen and the app. The server checks every request again. */
export default function Gate() {
  const [me, setMe] = useState<Me | null>(null), [checked, setChecked] = useState(false), [error, setError] = useState('');
  const [hash, setHash] = useState(location.hash);
  const check = () => { setError(''); api<Me>('/auth/me').then(m => { setMe(m); setChecked(true); }, e => { if (e.status === 401) setChecked(true); else setError(e.message); }); };
  useEffect(() => {
    check();
    const out = () => setMe(null), moved = () => setHash(location.hash);
    addEventListener('signed-out', out); addEventListener('hashchange', moved);
    return () => { removeEventListener('signed-out', out); removeEventListener('hashchange', moved); };
  }, []);
  const token = hash.match(/^#\/invite\/([\w-]+)$/)?.[1];
  if (token && !(me && !me.login)) return <Invite key={token} token={token} onDone={m => { setMe(m); setChecked(true); }} />;
  if (error) return <main className="front"><img src="/logo.webp" alt="PlanMyEvTrip" width="760" height="195" /><section><h1>Not connected</h1><div className="form"><p role="alert">{error}</p><div className="acts"><button type="button" className="btn main" onClick={check}>Try again</button></div></div></section></main>;
  if (!checked) return <Splash leaving={false} />;
  tracking.on = !!me?.login;
  return me ? <App key={me.username} me={me} /> : <Login onDone={setMe} />;
}
