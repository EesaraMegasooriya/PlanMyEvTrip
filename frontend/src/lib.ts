export type Charger = { source: string; id: string; current: string; powerKw: number | null; plugs: string[] };
export type Station = {
  id: string; operator: string; name: string; lat: number; lng: number; address: string; level: string;
  sources: string[]; plugs: string[]; currents: string[]; maxPowerKw: number | null; chargers: Charger[];
};
export type Live = {
  status: string; checkedAt: string | null; expiresAt: string | null;
  chargers: { id: string; status: string; plugs: { type: string; status: string }[] }[];
};
export type LiveMap = Record<string, Live>;
export type Spot = { name: string; lat: number; lng: number; area?: string };
export type Car = { id: string; name: string; plugs: string[]; rangeKm: number | null };
export type Filters = { current: '' | 'AC' | 'DC'; minKw: number; hiddenBrands: string[]; availableOnly: boolean; showUnknownPlugs: boolean; hideReported: boolean };
export type ReportKind = 'WORKING' | 'BROKEN' | 'BLOCKED' | 'GONE' | 'TIP';
export type DriverReport = { id: number; kind: ReportKind; note: string; at: string; mine: boolean };
/** The newest opinion of drivers about a charger, and how many people in a row share it. */
export type ReportSummary = { problem: boolean; kind: ReportKind; people: number; at: string };
export type ReportMap = Record<string, ReportSummary>;
export type Stop = { id: string; alongKm: number; extraMinutes: number; checkAccess: boolean };
export type Trip = { km: number; minutes: number; line: [number, number][]; stops: Stop[] };
export type Fit = 'yes' | 'adapter' | 'unknown' | 'no';

export const PLUGS: { id: string; use: string }[] = [
  { id: 'CCS2', use: 'Fast charging. Most new cars sold here' },
  { id: 'Type 2', use: 'Normal charging. Most new cars sold here' },
  { id: 'CHAdeMO', use: 'Fast charging. Most Japanese cars' },
  { id: 'Type 1', use: 'Normal charging. Most Japanese cars' },
  { id: 'GB/T', use: 'Some cars made for China' },
];
export const NO_FILTERS: Filters = { current: '', minKw: 0, hiddenBrands: [], availableOnly: false, showUnknownPlugs: true, hideReported: false };
export const STATUS: Record<string, string> = {
  AVAILABLE: 'Available', CHARGING: 'In use', INOPERATIVE: 'Offline', OUTOFORDER: 'Out of order',
  RESERVED: 'Reserved', BLOCKED: 'Blocked', UNKNOWN: 'Status unknown',
};

/** null means the brand gives no live status. An expired reading is never shown as current. */
export function statusOf(live: LiveMap, id: string, now = Date.now()): string | null {
  const l = live[id];
  if (!l) return null;
  return l.expiresAt && Date.parse(l.expiresAt) > now ? l.status : 'UNKNOWN';
}

export const REPORT_KINDS: { id: ReportKind; name: string; hint: string }[] = [
  { id: 'WORKING', name: 'Working', hint: 'For example: charged without a problem' },
  { id: 'BROKEN', name: 'Not working', hint: 'For example: the screen is dead' },
  { id: 'BLOCKED', name: 'Closed or blocked', hint: 'For example: the gate is locked at night' },
  { id: 'GONE', name: 'Not there', hint: 'For example: the charger was removed' },
  { id: 'TIP', name: 'Just a tip', hint: 'For example: it is behind the building' },
];
/** One person can be wrong, so a firm warning needs two. */
export const isFirm = (r?: ReportSummary) => !!r?.problem && r.people >= 2;
export function reportText(r: ReportSummary): string {
  if (!r.problem) return 'Reported working';
  if (!isFirm(r)) return 'Problem reported';
  return r.kind === 'GONE' ? 'Reported missing' : r.kind === 'BLOCKED' ? 'Reported closed' : 'Reported not working';
}
/** Drivers' warnings count only where there is no current live status. */
export const avoid = (reports: ReportMap, live: LiveMap, id: string, now = Date.now()) =>
  isFirm(reports[id]) && [null, 'UNKNOWN'].includes(statusOf(live, id, now));
export function ageText(at: string, now = Date.now()): string {
  const h = Math.floor((now - Date.parse(at)) / 3600000), d = Math.floor(h / 24);
  return h < 1 ? 'less than an hour ago' : h < 24 ? `${h} hour${h === 1 ? '' : 's'} ago` : `${d} day${d === 1 ? '' : 's'} ago`;
}

export function fitOf(s: Station, carPlugs: string[]): { fit: Fit; plugs: string[]; how: string } {
  const exact = s.plugs.filter(p => carPlugs.includes(p));
  if (exact.length) return { fit: 'yes', plugs: exact, how: '' };
  const type1 = carPlugs.includes('Type 1'), type2 = carPlugs.includes('Type 2');
  if (type1 && s.plugs.includes('Type 2')) return { fit: 'adapter', plugs: ['Type 2'], how: 'Needs a Type 2 to Type 1 cable or adapter' };
  if (type2 && s.plugs.includes('Type 1')) return { fit: 'adapter', plugs: ['Type 1'], how: 'Needs a Type 1 to Type 2 adapter' };
  const wall = s.plugs.filter(p => p.includes('3-pin'));
  if (wall.length) return { fit: 'adapter', plugs: wall, how: 'Needs your own portable charger' };
  // Some places list a charger without its plug, so "does not fit" would be a guess.
  if (!s.plugs.length || s.chargers.some(c => !c.plugs.length)) return { fit: 'unknown', plugs: [], how: '' };
  return { fit: 'no', plugs: [], how: '' };
}

export const brandOf = (s: Station) => s.operator || 'Unknown brand';

/** "hidden" counts places left out only because their type or power is not known. */
export function filterStations(all: Station[], f: Filters, car: Car | null, live: LiveMap, reports: ReportMap = {}, now = Date.now()) {
  let hidden = 0;
  const list = all.filter(s => {
    if (f.hiddenBrands.includes(brandOf(s))) return false;
    if (f.hideReported && isFirm(reports[s.id])) return false;
    if (f.availableOnly && statusOf(live, s.id, now) !== 'AVAILABLE') return false;
    if (car?.plugs.length) {
      const { fit } = fitOf(s, car.plugs);
      if (fit === 'no' || (fit === 'unknown' && !f.showUnknownPlugs)) return false;
    }
    if (f.current && s.currents.length && !s.currents.includes(f.current)) return false;
    if (f.minKw && s.maxPowerKw && s.maxPowerKw < f.minKw) return false;
    if ((f.current && !s.currents.length) || (f.minKw && !s.maxPowerKw)) { hidden++; return false; }
    return true;
  });
  return { list, hidden };
}

export const filterCount = (f: Filters) =>
  (f.current ? 1 : 0) + (f.minKw ? 1 : 0) + (f.hiddenBrands.length ? 1 : 0) + (f.showUnknownPlugs ? 0 : 1) + (f.hideReported ? 1 : 0);

export function km(a: { lat: number; lng: number }, b: { lat: number; lng: number }) {
  return 111.195 * Math.hypot(a.lat - b.lat, (a.lng - b.lng) * Math.cos((a.lat * Math.PI) / 180));
}
export const kmText = (d: number) => (d < 10 ? d.toFixed(1) : String(Math.round(d))) + ' km';
export const extraText = (s: Stop) => (s.extraMinutes < 1 ? 'on the way' : `+${Math.round(s.extraMinutes)} min`);
export const powerText = (s: Station) =>
  [s.currents.join(' and '), s.maxPowerKw ? `up to ${s.maxPowerKw} kW` : ''].filter(Boolean).join(', ') || 'Power not known';

/** The longest part of a trip with no charger the car can surely use. */
export function longestGap(positionsKm: number[], tripKm: number) {
  let last = 0, gap = 0, from = 0;
  for (const p of [...positionsKm].sort((a, b) => a - b).concat(tripKm)) {
    if (p - last > gap) { gap = p - last; from = last; }
    last = Math.max(last, p);
  }
  return { gap, from };
}

export class ApiError extends Error {
  constructor(message: string, public status: number) { super(message); }
}
export async function api<T>(path: string, body?: unknown, method = body === undefined ? 'GET' : 'POST', headers: Record<string, string> = {}): Promise<T> {
  let r: Response;
  try {
    const token = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1] ?? '';
    r = await fetch('/api/v1' + path, { method, headers: { ...headers, 'Content-Type': 'application/json', ...(method === 'GET' ? {} : { 'X-XSRF-TOKEN': token }) },
      body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError('PlanMyEvTrip is not reachable. Check your connection and try again.', 0);
  }
  if (r.status === 204) return undefined as T;
  const j = await r.json().catch(() => null);
  if (r.status === 401 && !path.startsWith('/auth/')) dispatchEvent(new Event('signed-out'));
  if (!r.ok || j === null) throw new ApiError(j?.message || (r.status === 401 ? 'Please sign in again.' : 'Something went wrong. Try again.'), r.status);
  return j as T;
}
/** With sign-in on, counts the use of a feature for the owner's activity page. Never sends typed text or a location. */
export const tracking = { on: false };
export const track = (kind: string, id = '') => { if (tracking.on) api('/events', { kind, id }).catch(() => {}); };

export function locate(): Promise<Spot> {
  return new Promise((ok, fail) => {
    if (!window.isSecureContext || !navigator.geolocation) {
      fail(new Error('This browser shares your location only over a secure connection. Type a town or place instead.'));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      p => ok({ name: 'My location', lat: p.coords.latitude, lng: p.coords.longitude }),
      () => fail(new Error('Your location is not available. Type a town or place instead.')),
      { timeout: 10000, enableHighAccuracy: true });
  });
}

/** Opens the phone's own maps app where there is one. */
/** Plain links, so no key is needed. They open the map app when it is installed, otherwise its website. */
export type Point = { lat: number; lng: number };
export type MapApp = 'google' | 'apple';
export const MAP_APPS: { id: MapApp; name: string }[] = [{ id: 'google', name: 'Google Maps' }, { id: 'apple', name: 'Apple Maps' }];
export const directionsUrl = (p: Point, app: MapApp) => app === 'apple' ? `https://maps.apple.com/?daddr=${p.lat},${p.lng}&dirflg=d`
  : `https://www.google.com/maps/dir/?api=1&destination=${p.lat},${p.lng}&travelmode=driving`;
export const placeUrl = (p: Point, app: MapApp, name = '') => app === 'apple' ? `https://maps.apple.com/?ll=${p.lat},${p.lng}&q=${encodeURIComponent(name || 'Location')}`
  : `https://www.google.com/maps/search/?api=1&query=${p.lat},${p.lng}`;
const MAP_KEY = 'planmyevtrip.map';
let mapApp: MapApp | null = null; // also kept here, for browsers that do not allow saving
export function loadMapApp(): MapApp {
  try { return mapApp ?? (localStorage.getItem(MAP_KEY) === 'apple' ? 'apple' : 'google'); } catch { return 'google'; }
}
export function saveMapApp(a: MapApp) {
  mapApp = a;
  try { localStorage.setItem(MAP_KEY, a); } catch { /* private browsing: works until the page closes */ }
}

const DEVICE_KEY = 'planmyevtrip.device';
let device = '';
/** A random code, made with the first report, so the same browser can change or delete it. It says nothing about the person. */
export function deviceId(create: boolean): string {
  try { device ||= localStorage.getItem(DEVICE_KEY) ?? ''; } catch { /* private browsing */ }
  if (!device && create) {
    device = Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');
    try { localStorage.setItem(DEVICE_KEY, device); } catch { /* works until the page closes */ }
  }
  return device;
}

const CAR_KEY = 'planmyevtrip.car';
export function loadCar(): Car | null {
  try {
    const c = JSON.parse(localStorage.getItem(CAR_KEY) || 'null');
    return c && typeof c.name === 'string' && Array.isArray(c.plugs) ? c : null;
  } catch { return null; }
}
export function saveCar(c: Car | null) {
  try { c ? localStorage.setItem(CAR_KEY, JSON.stringify(c)) : localStorage.removeItem(CAR_KEY); } catch { /* private browsing: works until the page closes */ }
}
