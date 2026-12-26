import { useEffect, useState } from 'react';

type Prompt = Event & { prompt: () => Promise<unknown> };
let ready: Prompt | null = null;
// The browser offers this once, soon after the page opens, so it is caught here and used when the person asks.
addEventListener('beforeinstallprompt', e => { e.preventDefault(); ready = e as Prompt; dispatchEvent(new Event('install-ready')); });
addEventListener('appinstalled', () => { ready = null; dispatchEvent(new Event('install-ready')); });

const installed = () => matchMedia('(display-mode: standalone)').matches || (navigator as { standalone?: boolean }).standalone === true;
const isApple = () => /iphone|ipad|ipod/i.test(navigator.userAgent) || (/macintosh/i.test(navigator.userAgent) && navigator.maxTouchPoints > 1);

export default function Install() {
  const [, redraw] = useState(0);
  useEffect(() => {
    const f = () => redraw(n => n + 1);
    addEventListener('install-ready', f);
    return () => removeEventListener('install-ready', f);
  }, []);
  if (installed()) return null;
  return (
    <div className="form">
      <h3>Install the app</h3>
      {ready ? <><p>Put PlanMyEvTrip on your home screen, like any other app.</p>
        <div className="acts"><button type="button" className="btn" onClick={() => { const p = ready; ready = null; p?.prompt().finally(() => redraw(n => n + 1)); }}>Install</button></div></>
        : isApple() ? <p>Open this page in Safari, tap <b>Share</b>, then <b>Add to Home Screen</b>.</p>
        : <p>Open your browser’s menu and choose <b>Install app</b> or <b>Add to Home screen</b>.</p>}
      <p className="muted">It updates by itself and needs an internet connection.</p>
    </div>
  );
}
