import { useEffect, useState } from 'react';
import { api, type Spot } from './lib';

let queue: Promise<unknown> = Promise.resolve(); // one lookup at a time, whichever box is typed in

/** Looks a place up after a short pause in typing. Only the latest text counts. */
export function usePlaces(text: string) {
  const [found, setFound] = useState<{ text: string; places: Spot[]; error: string }>({ text: '', places: [], error: '' });
  const q = text.trim();
  useEffect(() => {
    if (q.length < 3) return;
    let stale = false;
    const timer = setTimeout(() => {
      const job = queue.then(() => (stale ? null : api<Spot[]>('/places?q=' + encodeURIComponent(q))));
      queue = job.catch(() => null);
      job.then(p => { if (!stale && p) setFound({ text: q, places: p, error: '' }); },
        e => { if (!stale) setFound({ text: q, places: [], error: e.message }); });
    }, 400);
    return () => { stale = true; clearTimeout(timer); };
  }, [q]);
  const ready = q.length >= 3 && found.text === q;
  return { places: ready ? found.places : [], error: ready ? found.error : '', searching: q.length >= 3 && !ready };
}
