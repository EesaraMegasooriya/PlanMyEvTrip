import { useState } from 'react';
import Icon from './Icon';
import { loadMapApp, MAP_APPS, placeUrl, saveMapApp, track, type MapApp, type Point } from './lib';

export function MapChoice({ app, onChange }: { app: MapApp; onChange: (a: MapApp) => void }) {
  return (
    <fieldset className="mapchoice"><legend>Open directions in</legend>
      {MAP_APPS.map(a => <label key={a.id} className="tick"><input type="radio" name="mapapp" checked={app === a.id} onChange={() => { saveMapApp(a.id); onChange(a.id); }} /><span>{a.name}</span></label>)}
    </fieldset>
  );
}

/** The same choice as a stand-alone setting. */
export function MapSetting() {
  const [app, setApp] = useState(loadMapApp);
  return <MapChoice app={app} onChange={setApp} />;
}

/** Sends a map link, not a link to this app, because the other person may not have an account. */
export function Share({ name, detail = '', point, app, id = '' }: { name: string; detail?: string; point: Point; app: MapApp; id?: string }) {
  const [note, setNote] = useState('');
  const url = placeUrl(point, app, name);
  async function share() {
    setNote('');
    if (id) track('share', id);
    const text = [name, detail].filter(Boolean).join('\n');
    try {
      if (navigator.share) await navigator.share({ title: name, text, url });
      else { await navigator.clipboard.writeText(`${text}\n${url}`); setNote('Link copied. Paste it into a message.'); }
    } catch (e) {
      if ((e as Error).name !== 'AbortError') setNote(`Copy this link: ${url}`); // closing the share menu is not an error
    }
  }
  return <><button type="button" className="btn" onClick={share}><Icon name="share" />Share</button>{note && <p className="sharenote" role="status">{note}</p>}</>;
}
